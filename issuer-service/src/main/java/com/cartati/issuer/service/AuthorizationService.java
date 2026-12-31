package com.cartati.issuer.service;

import java.time.Clock;
import java.time.YearMonth;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.card.PanMasker;
import com.cartati.issuer.common.error.InvalidRequestException;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.config.IssuerProperties;
import com.cartati.issuer.crypto.CardDigests;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.Card;
import com.cartati.issuer.domain.Channel;
import com.cartati.issuer.domain.DeclineDetail;
import com.cartati.issuer.domain.OtpChallenge;
import com.cartati.issuer.domain.Refusal;
import com.cartati.issuer.dto.AuthorizationStateResponse;
import com.cartati.issuer.dto.CardData;
import com.cartati.issuer.dto.IssuerAuthorizationRequest;
import com.cartati.issuer.dto.IssuerAuthorizationResponse;
import com.cartati.issuer.dto.MerchantData;
import com.cartati.issuer.exception.IdempotencyConflictException;
import com.cartati.issuer.exception.InvalidCardException;
import com.cartati.issuer.exception.TransactionNotFoundException;
import com.cartati.issuer.idempotency.IdempotentExecutor;
import com.cartati.issuer.idempotency.IdempotentOperation;
import com.cartati.issuer.idempotency.IdempotentResponse;
import com.cartati.issuer.mapper.AuthorizationMapper;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.CardRepository;
import com.cartati.issuer.repository.OtpChallengeRepository;
import com.cartati.issuer.repository.ReversalTombstoneRepository;
import com.cartati.issuer.repository.TransactionLock;

/**
 * Décision d'autorisation, idempotente sur {@code transactionId} (voir {@link IdempotentExecutor}).
 * <ol>
 *   <li>verrou du transactionId : un reversal qui croise l'autorisation est traité avant ou après elle ;</li>
 *   <li>pierre tombale (reversal arrivé avant) : REFUSEE sans débit ;</li>
 *   <li>carte inconnue : 400 INVALID_CARD ; CVV ou expiration faux : FRAUDE_SUSPECTEE ;</li>
 *   <li>carte bloquée, expirée, plafonds, puis provision atomique (voir {@link AuthorizationDecision}) ;</li>
 *   <li>paiement en ligne (ECOMMERCE) : si les contrôles de la carte passent, EN_ATTENTE OTP_REQUIRED, sans
 *       provision ; la décision est prise à la vérification de l'OTP ({@link OtpService}).</li>
 * </ol>
 * Le PAN clair ne sert qu'à calculer son empreinte et sa forme masquée ; il n'est ni stocké ni journalisé.
 */
@Service
@Transactional(readOnly = true)
public class AuthorizationService {

    private static final Logger log = LoggerFactory.getLogger(AuthorizationService.class);

    private final AuthorizationRepository authorizationRepository;
    private final CardRepository cardRepository;
    private final ReversalTombstoneRepository tombstoneRepository;
    private final OtpChallengeRepository challengeRepository;
    private final TransactionLock transactionLock;
    private final IdempotentExecutor idempotency;
    private final AuthorizationDecision decision;
    private final OtpService otpService;
    private final CardDigests digests;
    private final AuthorizationMapper mapper;
    private final String issuerId;
    private final Clock clock;

    public AuthorizationService(AuthorizationRepository authorizationRepository, CardRepository cardRepository,
                                ReversalTombstoneRepository tombstoneRepository,
                                OtpChallengeRepository challengeRepository, TransactionLock transactionLock,
                                IdempotentExecutor idempotency, AuthorizationDecision decision, OtpService otpService,
                                CardDigests digests, AuthorizationMapper mapper, IssuerProperties properties,
                                Clock clock) {
        this.authorizationRepository = authorizationRepository;
        this.cardRepository = cardRepository;
        this.tombstoneRepository = tombstoneRepository;
        this.challengeRepository = challengeRepository;
        this.transactionLock = transactionLock;
        this.idempotency = idempotency;
        this.decision = decision;
        this.otpService = otpService;
        this.digests = digests;
        this.mapper = mapper;
        this.issuerId = properties.issuerId();
        this.clock = clock;
    }

    @Transactional
    public IdempotentResponse authorize(IssuerAuthorizationRequest request) {
        if (request.issuerId() != null && !request.issuerId().equals(issuerId)) {
            throw new InvalidRequestException("Demande adressée à un autre émetteur");
        }
        return idempotency.execute(IdempotentOperation.AUTHORIZATION, request.transactionId().toString(),
                requestHash(request), () -> decide(request));
    }

    /** Dernier état connu (le switch le consulte après une réponse perdue). */
    public AuthorizationStateResponse findByTransactionId(UUID transactionId) {
        Authorization authorization = authorizationRepository.findById(transactionId)
                .orElseThrow(TransactionNotFoundException::new);
        OtpChallenge challenge = authorization.isAwaitingOtp()
                ? challengeRepository.findById(transactionId).orElse(null) : null;
        return mapper.toState(authorization, challenge);
    }

    private IssuerAuthorizationResponse decide(IssuerAuthorizationRequest request) {
        UUID transactionId = request.transactionId();
        transactionLock.lock(transactionId);
        if (authorizationRepository.existsById(transactionId)) {
            // Décidée avant l'existence des réponses stockées : impossible de vérifier que c'est la même demande
            throw new IdempotencyConflictException();
        }

        Optional<Card> found = request.card() != null
                ? cardRepository.findByPanHashForUpdate(digests.panHash(request.card().pan()))
                : cardRepository.findByCardRefForUpdate(request.cardRef());
        String maskedPan = request.card() != null ? PanMasker.mask(request.card().pan())
                : found.map(Card::getMaskedPan).orElseThrow(InvalidCardException::new);
        Authorization.Request described = describe(request, maskedPan);
        if (tombstoneRepository.existsById(transactionId)) {
            Authorization refused = Authorization.tombstoned(described, clock.instant());
            authorizationRepository.saveAndFlush(refused);
            log.warn("Autorisation {} refusée : un reversal a déjà été reçu (pierre tombale), aucun débit",
                    transactionId);
            return mapper.toResponse(refused, null);
        }

        Card card = found.orElseThrow(InvalidCardException::new);
        Authorization authorization = Authorization.create(described, card, clock.instant());
        Optional<Refusal> refusal = request.card() == null ? Optional.empty() : credentialsRefusal(card, request.card());
        if (refusal.isEmpty() && request.channel() == Channel.ECOMMERCE) {
            refusal = decision.cardRefusal(card, authorization);
            if (refusal.isEmpty()) {
                return awaitOtp(authorization, card);
            }
        }
        if (refusal.isPresent()) {
            authorization.refuse(refusal.get(), clock.instant());
        } else {
            decision.provision(authorization, card);
        }
        authorizationRepository.saveAndFlush(authorization);
        logDecision(authorization);
        return mapper.toResponse(authorization, null);
    }

    /** Contrôles passés : aucune provision avant l'OTP ; le code part dans la boîte SMS du porteur. */
    private IssuerAuthorizationResponse awaitOtp(Authorization authorization, Card card) {
        authorization.awaitOtp(clock.instant());
        authorizationRepository.saveAndFlush(authorization);
        OtpChallenge challenge = otpService.open(authorization, card);
        log.info("Autorisation {} : EN_ATTENTE (OTP_REQUIRED) pour {} MAD, carte {}, commerçant {}",
                authorization.getTransactionId(), authorization.getAmount(), authorization.getMaskedPan(),
                authorization.getMerchantId());
        return mapper.toResponse(authorization, challenge);
    }

    /**
     * Le CVV, s'il est fourni, et la date d'expiration doivent être ceux de la carte : sinon les données ont été
     * devinées ou volées (FRAUDE_SUSPECTEE). Une carte réellement expirée a sa vraie date et reçoit CARTE_EXPIREE
     * plus loin.
     */
    private Optional<Refusal> credentialsRefusal(Card card, CardData data) {
        if (data.cvv() != null && !digests.cvvMatches(data.pan(), data.cvv(), card.getCvvHash())) {
            return Optional.of(Refusal.fraud(DeclineDetail.INVALID_CVV));
        }
        return card.getExpiry().equals(YearMonth.of(data.expiryYear(), data.expiryMonth())) ? Optional.empty()
                : Optional.of(Refusal.fraud(DeclineDetail.INVALID_EXPIRY));
    }

    private static Authorization.Request describe(IssuerAuthorizationRequest request, String maskedPan) {
        MerchantData merchant = request.merchant();
        return new Authorization.Request(request.transactionId(), Money.ofCents(request.amount()), request.currency(),
                request.channel(), merchant.merchantId(), merchant.country(), merchant.categoryCode(), maskedPan,
                request.requestedAt());
    }

    /** Tous les champs métier ; pas {@code requestedAt}, qui change à chaque envoi. */
    private String requestHash(IssuerAuthorizationRequest request) {
        MerchantData merchant = request.merchant();
        CardData card = request.card() != null ? request.card() : new CardData(null, null, null, null);
        return digests.requestHash(request.transactionId(), request.channel(), request.amount(), request.currency(),
                merchant.merchantId(), merchant.country(), merchant.categoryCode(), card.pan(), card.expiryMonth(),
                card.expiryYear(), card.cvv(), request.cardRef(), request.issuerId());
    }

    private static void logDecision(Authorization authorization) {
        log.info("Autorisation {} : {}{} pour {} MAD, carte {}, commerçant {}", authorization.getTransactionId(),
                authorization.getStatus(),
                authorization.getRefusalCode() == null ? "" : " (" + authorization.getRefusalCode() + ")",
                authorization.getAmount(), authorization.getMaskedPan(), authorization.getMerchantId());
    }
}

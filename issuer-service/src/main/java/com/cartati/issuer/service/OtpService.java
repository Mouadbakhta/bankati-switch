package com.cartati.issuer.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.config.IssuerProperties;
import com.cartati.issuer.crypto.CardDigests;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.Card;
import com.cartati.issuer.domain.Notification;
import com.cartati.issuer.domain.NotificationType;
import com.cartati.issuer.domain.OtpChallenge;
import com.cartati.issuer.dto.OtpChallengeResponse;
import com.cartati.issuer.dto.OtpVerifyRequest;
import com.cartati.issuer.exception.CardNotFoundException;
import com.cartati.issuer.exception.OtpNotExpectedException;
import com.cartati.issuer.exception.TransactionNotFoundException;
import com.cartati.issuer.mapper.AuthorizationMapper;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.CardRepository;
import com.cartati.issuer.repository.NotificationRepository;
import com.cartati.issuer.repository.OtpChallengeRepository;
import com.cartati.issuer.repository.TransactionLock;

/**
 * 3D Secure simplifié. Un paiement ECOMMERCE reste EN_ATTENTE (OTP_REQUIRED) sans provision ; un code à 6
 * chiffres est déposé dans la boîte SMS simulée du porteur. La vérification réussie pose la provision avec les
 * mêmes contrôles que l'autorisation directe ({@link AuthorizationDecision}).
 * <p>
 * Un mauvais code n'est PAS une exception : l'essai consommé est enregistré et validé avec la transaction
 * (aucun rollback ne peut le faire disparaître, donc pas de force brute en provoquant des erreurs).
 * L'OTP clair n'existe qu'en mémoire et dans le SMS ; il n'est jamais journalisé.
 */
@Service
@Transactional(readOnly = true)
public class OtpService {

    private static final Logger log = LoggerFactory.getLogger(OtpService.class);

    private final AuthorizationRepository authorizationRepository;
    private final OtpChallengeRepository challengeRepository;
    private final NotificationRepository notificationRepository;
    private final CardRepository cardRepository;
    private final TransactionLock transactionLock;
    private final AuthorizationDecision decision;
    private final OtpGenerator otpGenerator;
    private final CardDigests digests;
    private final AuthorizationMapper mapper;
    private final IssuerProperties.Otp settings;
    private final Clock clock;

    public OtpService(AuthorizationRepository authorizationRepository, OtpChallengeRepository challengeRepository,
                      NotificationRepository notificationRepository, CardRepository cardRepository,
                      TransactionLock transactionLock, AuthorizationDecision decision, OtpGenerator otpGenerator,
                      CardDigests digests, AuthorizationMapper mapper, IssuerProperties properties, Clock clock) {
        this.authorizationRepository = authorizationRepository;
        this.challengeRepository = challengeRepository;
        this.notificationRepository = notificationRepository;
        this.cardRepository = cardRepository;
        this.transactionLock = transactionLock;
        this.decision = decision;
        this.otpGenerator = otpGenerator;
        this.digests = digests;
        this.mapper = mapper;
        this.settings = properties.otp();
        this.clock = clock;
    }

    /** Premier défi d'une autorisation qui vient de passer EN_ATTENTE (dans la transaction de l'autorisation). */
    @Transactional(propagation = Propagation.MANDATORY)
    public OtpChallenge open(Authorization authorization, Card card) {
        Instant now = clock.instant();
        String otp = otpGenerator.next();
        OtpChallenge challenge = OtpChallenge.create(authorization.getTransactionId(),
                digests.otpHash(authorization.getTransactionId(), otp), now.plus(settings.ttl()),
                settings.maxAttempts(), now);
        challengeRepository.saveAndFlush(challenge);
        sendSms(card, authorization, otp, now);
        return challenge;
    }

    /** Renvoi : nouveau code et nouvelle durée de vie, l'ancien code ne vaut plus rien, les essais restent. */
    @Transactional
    public OtpChallengeResponse resend(UUID transactionId) {
        transactionLock.lock(transactionId);
        Authorization authorization = authorizationRepository.findById(transactionId)
                .orElseThrow(TransactionNotFoundException::new);
        OtpChallenge challenge = pendingChallenge(authorization);
        Instant now = clock.instant();
        String otp = otpGenerator.next();
        challenge.renew(digests.otpHash(transactionId, otp), now.plus(settings.ttl()), now);
        challengeRepository.saveAndFlush(challenge);
        sendSms(card(authorization), authorization, otp, now);
        return mapper.toChallengeResponse(challenge);
    }

    /**
     * Vérification. Bon code : provision (AUTORISEE ou REFUSEE). Mauvais code : EN_ATTENTE avec les essais
     * restants, puis REFUSEE OTP_INVALIDE au dernier essai ou si le code a expiré. Une transaction déjà décidée
     * rejoue sa décision (idempotence).
     */
    @Transactional
    public AuthorizationService.Result verify(OtpVerifyRequest request) {
        transactionLock.lock(request.transactionId());
        Authorization authorization = authorizationRepository.findById(request.transactionId())
                .orElseThrow(TransactionNotFoundException::new);
        if (authorization.getStatus() != TransactionStatus.EN_ATTENTE) {
            return new AuthorizationService.Result(mapper.toResponse(authorization, null), true);
        }
        OtpChallenge challenge = pendingChallenge(authorization);
        Instant now = clock.instant();
        OtpChallenge.Outcome outcome = challenge.attempt(digests.otpHash(request.transactionId(), request.otp()), now);
        switch (outcome) {
            case ACCEPTED -> decision.provision(authorization, lockedCard(authorization));
            case EXPIRED, EXHAUSTED -> authorization.refuse(RefusalCode.OTP_INVALIDE, now);
            case WRONG -> log.info("OTP faux pour {} : {} essai(s) restant(s)", authorization.getTransactionId(),
                    challenge.getAttemptsLeft());
        }
        // La provision (UPDATE avec clearAutomatically) détache les entités : save() les fusionne
        challenge = challengeRepository.saveAndFlush(challenge);
        authorization = authorizationRepository.saveAndFlush(authorization);
        if (outcome != OtpChallenge.Outcome.WRONG) {
            log.info("OTP {} pour {} : {}{}", outcome, authorization.getTransactionId(), authorization.getStatus(),
                    authorization.getRefusalCode() == null ? "" : " (" + authorization.getRefusalCode() + ")");
        }
        return new AuthorizationService.Result(mapper.toResponse(authorization, challenge), false);
    }

    private OtpChallenge pendingChallenge(Authorization authorization) {
        if (!authorization.isAwaitingOtp()) {
            throw new OtpNotExpectedException();
        }
        return challengeRepository.findById(authorization.getTransactionId())
                .orElseThrow(OtpNotExpectedException::new);
    }

    private Card card(Authorization authorization) {
        return cardRepository.findById(authorization.getCardId()).orElseThrow(CardNotFoundException::new);
    }

    /** Carte verrouillée pour la décision finale, comme pour une autorisation directe. */
    private Card lockedCard(Authorization authorization) {
        return cardRepository.findByIdForUpdate(authorization.getCardId()).orElseThrow(CardNotFoundException::new);
    }

    /** Le SMS est le seul endroit où le code existe en clair ; seule la date d'expiration est journalisée. */
    private void sendSms(Card card, Authorization authorization, String otp, Instant now) {
        String merchant = authorization.getMerchantName() != null ? authorization.getMerchantName()
                : authorization.getMerchantId();
        String message = "CARTATI : votre code de paiement est " + otp + " pour " + authorization.getAmount()
                + " MAD chez " + merchant + " (carte " + authorization.getMaskedPan() + "). Valable "
                + settings.ttl().toMinutes() + " min. Ne le communiquez à personne.";
        notificationRepository.save(Notification.send(card.getCardholderId(), NotificationType.OTP,
                authorization.getTransactionId(), message, now));
        log.info("OTP envoyé au porteur pour {} (expire dans {} min)", authorization.getTransactionId(),
                settings.ttl().toMinutes());
    }
}

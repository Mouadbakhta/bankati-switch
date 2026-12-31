package com.cartati.issuer.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.card.PanMasker;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.config.IssuerProperties;
import com.cartati.issuer.crypto.CardDigests;
import com.cartati.issuer.crypto.PanCipher;
import com.cartati.issuer.crypto.PanGenerator;
import com.cartati.issuer.domain.Account;
import com.cartati.issuer.domain.BlockReason;
import com.cartati.issuer.domain.Card;
import com.cartati.issuer.domain.CardType;
import com.cartati.issuer.domain.Cardholder;
import com.cartati.issuer.domain.KycLevel;
import com.cartati.issuer.domain.LedgerEntry;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.dto.CardClosureResponse;
import com.cartati.issuer.dto.CardLimitsRequest;
import com.cartati.issuer.dto.CardResponse;
import com.cartati.issuer.dto.CloseCardRequest;
import com.cartati.issuer.dto.IssueCardRequest;
import com.cartati.issuer.dto.IssuePrepaidCardRequest;
import com.cartati.issuer.dto.IssueVirtualCardRequest;
import com.cartati.issuer.dto.IssuedCardResponse;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.CardNotFoundException;
import com.cartati.issuer.exception.CardholderNotFoundException;
import com.cartati.issuer.exception.InvalidAccountException;
import com.cartati.issuer.exception.InvalidVirtualCardException;
import com.cartati.issuer.mapper.CardMapper;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.CardRepository;
import com.cartati.issuer.repository.CardholderRepository;
import com.cartati.issuer.security.CurrentCaller;

/**
 * Cycle de vie des cartes : émission (classique, prépayée, virtuelle), consultation, blocage/opposition, plafonds, clôture.
 * Le PAN clair n'existe qu'en mémoire pendant l'émission ; il est chiffré, hashé et masqué avant toute
 * persistance, et n'est JAMAIS journalisé (seulement la forme masquée).
 */
@Service
@Transactional(readOnly = true)
public class CardService {

    private static final Logger log = LoggerFactory.getLogger(CardService.class);
    private static final int MAX_PAN_ATTEMPTS = 5;

    private final CardRepository cardRepository;
    private final AccountRepository accountRepository;
    private final CardholderRepository cardholderRepository;
    private final CardholderService cardholderService;
    private final LedgerWriter ledgerWriter;
    private final PanGenerator panGenerator;
    private final PanCipher panCipher;
    private final CardDigests digests;
    private final IssuerProperties properties;
    private final CardMapper mapper;
    private final CurrentCaller caller;
    private final Clock clock;

    public CardService(CardRepository cardRepository, AccountRepository accountRepository,
                       CardholderRepository cardholderRepository, CardholderService cardholderService,
                       LedgerWriter ledgerWriter, PanGenerator panGenerator, PanCipher panCipher, CardDigests digests,
                       IssuerProperties properties, CardMapper mapper, CurrentCaller caller, Clock clock) {
        this.cardRepository = cardRepository;
        this.accountRepository = accountRepository;
        this.cardholderRepository = cardholderRepository;
        this.cardholderService = cardholderService;
        this.ledgerWriter = ledgerWriter;
        this.panGenerator = panGenerator;
        this.panCipher = panCipher;
        this.digests = digests;
        this.properties = properties;
        this.mapper = mapper;
        this.caller = caller;
        this.clock = clock;
    }

    @Transactional
    public IssuedCardResponse issueClassic(IssueCardRequest request) {
        Account account = accountRepository.findById(request.accountId()).orElseThrow(AccountNotFoundException::new);
        if (!account.isOpenCurrentAccount()) {
            throw new InvalidAccountException("Une carte classique s'émet sur un compte courant ouvert");
        }
        return issue(CardType.CLASSIC, account, request.dailyLimit(), request.monthlyLimit());
    }

    /** Prépayée : un compte PREPAID vide (plafond du niveau KYC) est ouvert pour elle, puis la carte. */
    @Transactional
    public IssuedCardResponse issuePrepaid(IssuePrepaidCardRequest request) {
        Cardholder cardholder = cardholderRepository.findById(request.cardholderId())
                .orElseThrow(CardholderNotFoundException::new);
        KycLevel kyc = request.kycLevel() != null ? request.kycLevel() : KycLevel.BASIC;
        Account account = accountRepository.save(Account.openPrepaid(cardholder.getId(), kyc,
                Money.ofCents(properties.prepaid().ceiling(kyc))));
        log.info("Compte prépayé {} ouvert pour le porteur {} (KYC {}, plafond {} MAD)", account.getId(),
                cardholder.getId(), kyc, account.getMaxBalance());
        return issue(CardType.PREPAID, account, request.dailyLimit(), request.monthlyLimit());
    }

    /**
     * Virtuelle temporaire sur un compte courant du porteur (le client la crée lui-même depuis son application).
     * Pas de solde propre : elle débite son compte de financement, dans la limite de son montant maximum cumulé.
     */
    @Transactional
    public IssuedCardResponse issueVirtual(IssueVirtualCardRequest request) {
        Account funding = cardholderService.accessibleAccount(request.fundingAccountId());
        if (!funding.isOpenCurrentAccount()) {
            throw new InvalidAccountException("Une carte virtuelle est financée par un compte courant ouvert");
        }
        IssuerProperties.VirtualCard rules = properties.virtualCard();
        Duration validity = request.validityMinutes() != null ? Duration.ofMinutes(request.validityMinutes())
                : rules.defaultValidity();
        if (validity.compareTo(rules.maxValidity()) > 0) {
            throw new InvalidVirtualCardException("Durée de validité au plus " + rules.maxValidity().toHours() + " h");
        }
        Money maxAmount = Money.ofCents(request.maxAmount());
        if (maxAmount.isGreaterThan(Money.ofCents(rules.maxAmount()))) {
            throw new InvalidVirtualCardException("Montant maximum au plus " + Money.ofCents(rules.maxAmount()) + " MAD");
        }
        String pan = uniquePan(CardType.VIRTUAL);
        String cvv = panGenerator.newCvv();
        Instant validUntil = clock.instant().plus(validity);
        Card card = Card.issueVirtual(funding.getId(), funding.getCardholderId(), protect(pan, cvv), request.usage(),
                validUntil, maxAmount, request.merchantId());
        cardRepository.save(card);
        log.info("Carte VIRTUAL {} ({}) émise sur le compte {} : {}, {} MAD max, jusqu'à {}{}", card.getId(),
                card.getVirtualUsage(), funding.getId(), card.getMaskedPan(), maxAmount, card.getValidUntil(),
                card.getAllowedMerchantId() == null ? "" : ", commerçant " + card.getAllowedMerchantId());
        return new IssuedCardResponse(mapper.toResponse(card), pan, cvv);
    }

    private IssuedCardResponse issue(CardType type, Account account, Long dailyLimit, Long monthlyLimit) {
        IssuerProperties.Limits limits = properties.limits();
        Money daily = Money.ofCents(dailyLimit != null ? dailyLimit : limits.defaultDaily());
        Money monthly = Money.ofCents(monthlyLimit != null ? monthlyLimit : limits.defaultMonthly());

        String pan = uniquePan(type);
        String cvv = panGenerator.newCvv();
        Card.ProtectedPan protectedPan = protect(pan, cvv);
        YearMonth expiry = YearMonth.now(clock).plusYears(properties.cardValidityYears());

        Card card = type == CardType.PREPAID
                ? Card.issuePrepaid(account.getId(), account.getCardholderId(), protectedPan, expiry, daily, monthly)
                : Card.issueClassic(account.getId(), account.getCardholderId(), protectedPan, expiry, daily, monthly);
        validateAgainstMaximums(card, daily, monthly);
        cardRepository.save(card);
        log.info("Carte {} {} émise sur le compte {} : {}, expire {}", type, card.getId(), account.getId(),
                card.getMaskedPan(), expiry);
        return new IssuedCardResponse(mapper.toResponse(card), pan, cvv);
    }

    /**
     * Clôture d'une prépayée ou révocation d'une virtuelle (rien à rembourser : elle n'a pas de solde propre, et
     * ses autorisations déjà accordées gardent leur provision sur le compte de financement).
     * Prépayée : la carte passe CLOSED et son solde est viré sur un compte courant du porteur, dans
     * une transaction, la carte verrouillée (une autorisation simultanée voit la carte close après nous, ou pose
     * sa provision avant nous et la clôture est refusée avec PROVISIONS_EN_COURS). Idempotente : une carte déjà
     * close renvoie la même réponse.
     */
    @Transactional
    public CardClosureResponse close(UUID cardId, CloseCardRequest request) {
        Card card = cardRepository.findByIdForUpdate(cardId).orElseThrow(CardNotFoundException::new);
        checkAccess(card);
        if (card.isClosed()) {
            return closureReplay(card);
        }
        Account refundAccount = card.getType() == CardType.PREPAID ? refundAccount(card, request) : null;
        card.close(clock.instant());
        cardRepository.saveAndFlush(card);
        Money refunded = Money.ZERO;
        if (refundAccount != null) {
            refunded = ledgerWriter.closePrepaid(card.getAccountId(), card.getId(), refundAccount.getId());
        }
        log.info("Carte {} {} ({}) clôturée, {} MAD remboursés", card.getType(), card.getId(), card.getMaskedPan(),
                refunded);
        return new CardClosureResponse(mapper.toResponse(card), refunded.toCents(),
                refunded.isPositive() ? refundAccount.getId() : null);
    }

    /** Compte courant ouvert du même porteur : celui demandé, sinon le plus ancien. */
    private Account refundAccount(Card card, CloseCardRequest request) {
        if (request != null && request.refundAccountId() != null) {
            Account account = cardholderService.accessibleAccount(request.refundAccountId());
            if (!account.isOpenCurrentAccount() || !account.getCardholderId().equals(card.getCardholderId())) {
                throw new InvalidAccountException("Le remboursement va sur un compte courant ouvert du porteur");
            }
            return account;
        }
        return accountRepository.findByCardholderIdOrderByCreatedAt(card.getCardholderId()).stream()
                .filter(Account::isOpenCurrentAccount).findFirst()
                .orElseThrow(() -> new InvalidAccountException("Aucun compte courant ouvert pour rembourser le solde"));
    }

    /** Réponse d'une clôture déjà faite, reconstruite depuis le ledger (virement TRANSFER_IN, clé : cardId). */
    private CardClosureResponse closureReplay(Card card) {
        var refund = ledgerWriter.find(card.getId(), LedgerEntryType.TRANSFER_IN);
        return new CardClosureResponse(mapper.toResponse(card),
                refund.map(e -> e.getAmount().toCents()).orElse(0L), refund.map(LedgerEntry::getAccountId).orElse(null));
    }

    private Card.ProtectedPan protect(String pan, String cvv) {
        return new Card.ProtectedPan(panCipher.encrypt(pan), digests.panHash(pan), PanMasker.mask(pan),
                digests.cvvHash(pan, cvv));
    }

    public CardResponse findById(UUID cardId) {
        return mapper.toResponse(accessibleCard(cardId));
    }

    public List<CardResponse> findByAccount(UUID accountId) {
        Account account = cardholderService.accessibleAccount(accountId);
        return cardRepository.findByAccountIdOrderByCreatedAt(account.getId()).stream().map(mapper::toResponse).toList();
    }

    @Transactional
    public CardResponse block(UUID cardId, BlockReason reason) {
        Card card = accessibleCard(cardId);
        card.block(reason, clock.instant());
        cardRepository.saveAndFlush(card);
        log.info("Carte {} ({}) bloquée : {}", card.getId(), card.getMaskedPan(), card.getBlockReason());
        return mapper.toResponse(card);
    }

    @Transactional
    public CardResponse unblock(UUID cardId) {
        Card card = accessibleCard(cardId);
        card.unblock();
        cardRepository.saveAndFlush(card);
        log.info("Carte {} ({}) débloquée", card.getId(), card.getMaskedPan());
        return mapper.toResponse(card);
    }

    @Transactional
    public CardResponse changeLimits(UUID cardId, CardLimitsRequest request) {
        Card card = accessibleCard(cardId);
        IssuerProperties.Limits limits = properties.limits();
        card.changeLimits(Money.ofCents(request.dailyLimit()), Money.ofCents(request.monthlyLimit()),
                Money.ofCents(limits.maxDaily()), Money.ofCents(limits.maxMonthly()));
        cardRepository.saveAndFlush(card);
        return mapper.toResponse(card);
    }

    /** Un PAN neuf : en cas (improbable) de collision avec une carte existante, on en tire un autre. */
    private String uniquePan(CardType type) {
        for (int attempt = 0; attempt < MAX_PAN_ATTEMPTS; attempt++) {
            String pan = panGenerator.newPan(properties.bins().of(type));
            if (!cardRepository.existsByPanHash(digests.panHash(pan))) {
                return pan;
            }
        }
        throw new IllegalStateException("Impossible de générer un PAN unique");
    }

    private void validateAgainstMaximums(Card card, Money daily, Money monthly) {
        IssuerProperties.Limits limits = properties.limits();
        card.changeLimits(daily, monthly, Money.ofCents(limits.maxDaily()), Money.ofCents(limits.maxMonthly()));
    }

    /** La carte, si elle existe et si l'appelant y a droit (back-office ou porteur) ; sinon 404 CARTE_INCONNUE. */
    Card accessibleCard(UUID cardId) {
        Card card = cardRepository.findById(cardId).orElseThrow(CardNotFoundException::new);
        checkAccess(card);
        return card;
    }

    private void checkAccess(Card card) {
        if (caller.isBackOffice()) {
            return;
        }
        UUID userId = caller.userIdOrNull();
        boolean owner = userId != null && cardholderRepository.findById(card.getCardholderId())
                .map(c -> c.isOwnedBy(userId)).orElse(false);
        if (!owner) {
            throw new CardNotFoundException();
        }
    }
}

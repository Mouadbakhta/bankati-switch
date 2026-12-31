package com.cartati.issuer.service;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.config.IssuerProperties;
import com.cartati.issuer.domain.Account;
import com.cartati.issuer.domain.AccountStatus;
import com.cartati.issuer.domain.AccountType;
import com.cartati.issuer.domain.Card;
import com.cartati.issuer.domain.CardType;
import com.cartati.issuer.domain.LedgerEntry;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.dto.AccountResponse;
import com.cartati.issuer.dto.KycRequest;
import com.cartati.issuer.dto.TopupRequest;
import com.cartati.issuer.dto.TopupResponse;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.CardClosedException;
import com.cartati.issuer.exception.IdempotencyConflictException;
import com.cartati.issuer.exception.InvalidAccountException;
import com.cartati.issuer.exception.KycCeilingExceededException;
import com.cartati.issuer.exception.UnsupportedCardOperationException;
import com.cartati.issuer.mapper.CardholderMapper;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.security.CurrentCaller;

/**
 * Carte prépayée : recharges (idempotentes sur {@code topupId}) et niveau KYC.
 * <ul>
 *   <li>pas de découvert : la carte débite son propre compte PREPAID, et la provision d'une autorisation exige le
 *       disponible (même UPDATE conditionnel que pour une classique) ;</li>
 *   <li>plafond KYC : contrôlé par l'UPDATE de recharge lui-même (disponible + provisions + recharge ≤ plafond) ;</li>
 *   <li>recharge et paiement simultanés : deux UPDATE atomiques sur la même ligne, appliqués l'un après l'autre
 *       par PostgreSQL, chacun avec son mouvement au ledger : le solde reste exact.</li>
 * </ul>
 */
@Service
public class PrepaidService {

    private static final Logger log = LoggerFactory.getLogger(PrepaidService.class);

    private final CardService cardService;
    private final CardholderService cardholderService;
    private final AccountRepository accountRepository;
    private final LedgerWriter ledgerWriter;
    private final CardholderMapper mapper;
    private final IssuerProperties properties;
    private final CurrentCaller caller;

    public PrepaidService(CardService cardService, CardholderService cardholderService,
                          AccountRepository accountRepository, LedgerWriter ledgerWriter, CardholderMapper mapper,
                          IssuerProperties properties, CurrentCaller caller) {
        this.cardService = cardService;
        this.cardholderService = cardholderService;
        this.accountRepository = accountRepository;
        this.ledgerWriter = ledgerWriter;
        this.mapper = mapper;
        this.properties = properties;
        this.caller = caller;
    }

    /** Résultat d'une recharge ; {@code replayed} : réponse d'une requête déjà traitée. */
    public record Result(TopupResponse response, boolean replayed) {
    }

    /**
     * Hors transaction (NOT_SUPPORTED), comme le versement : l'écriture a sa propre transaction dans
     * {@link LedgerWriter}, annulée en entier sur doublon ; on relit alors la recharge gagnante.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Result topUp(UUID cardId, TopupRequest request) {
        Card card = cardService.accessibleCard(cardId);
        if (card.getType() != CardType.PREPAID) {
            throw new UnsupportedCardOperationException("Seule une carte prépayée se recharge");
        }
        Money amount = Money.ofCents(request.amount());
        Optional<LedgerEntry> existing = ledgerWriter.find(request.topupId(), LedgerEntryType.TOPUP);
        if (existing.isPresent()) {
            return replay(existing.get(), card, amount, request.sourceAccountId());
        }
        if (card.isClosed()) {
            throw new CardClosedException();
        }
        UUID sourceAccountId = checkedSource(card, request.sourceAccountId());
        try {
            LedgerEntry entry = ledgerWriter.topUp(card.getAccountId(), amount, request.topupId(), sourceAccountId);
            log.info("Recharge {} de {} MAD sur la prépayée {} ({})", request.topupId(), amount, card.getId(),
                    sourceAccountId == null ? "espèces" : "depuis le compte " + sourceAccountId);
            return new Result(toResponse(entry, card, sourceAccountId), false);
        } catch (DataIntegrityViolationException e) {
            LedgerEntry winner = ledgerWriter.find(request.topupId(), LedgerEntryType.TOPUP).orElseThrow(() -> e);
            return replay(winner, card, amount, request.sourceAccountId());
        }
    }

    /**
     * Changement de niveau KYC (agent) : nouveau plafond, refusé si le solde actuel le dépasse déjà.
     */
    @Transactional
    public AccountResponse changeKyc(UUID accountId, KycRequest request) {
        Account account = accountRepository.findById(accountId).orElseThrow(AccountNotFoundException::new);
        if (account.getType() != AccountType.PREPAID) {
            throw new InvalidAccountException("Le niveau KYC ne concerne que le compte d'une carte prépayée");
        }
        if (account.getStatus() == AccountStatus.CLOSED) {
            throw new CardClosedException();
        }
        long ceiling = properties.prepaid().ceiling(request.kycLevel());
        if (accountRepository.changeKyc(accountId, request.kycLevel().name(), ceiling) != 1) {
            throw new KycCeilingExceededException("Le solde actuel dépasse le plafond du niveau " + request.kycLevel()
                    + " (" + Money.ofCents(ceiling) + " MAD)");
        }
        log.info("Compte prépayé {} : KYC {} → {}", accountId, account.getKycLevel(), request.kycLevel());
        return mapper.toResponse(accountRepository.findById(accountId).orElseThrow(AccountNotFoundException::new));
    }

    /**
     * Source de la recharge : un compte courant ouvert du porteur de la carte. Sans source, des espèces remises
     * au guichet : réservé au back-office (un client ne crée pas d'argent).
     */
    private UUID checkedSource(Card card, UUID sourceAccountId) {
        if (sourceAccountId == null) {
            if (!caller.isBackOffice()) {
                throw new InvalidAccountException("Indiquer le compte courant qui finance la recharge");
            }
            return null;
        }
        Account source = cardholderService.accessibleAccount(sourceAccountId);
        if (!source.isOpenCurrentAccount() || !source.getCardholderId().equals(card.getCardholderId())) {
            throw new InvalidAccountException("Une recharge est financée par un compte courant ouvert du porteur");
        }
        return source.getId();
    }

    private Result replay(LedgerEntry entry, Card card, Money amount, UUID sourceAccountId) {
        UUID recordedSource = ledgerWriter.find(entry.getOperationId(), LedgerEntryType.TRANSFER_OUT)
                .map(LedgerEntry::getAccountId).orElse(null);
        if (!entry.getAccountId().equals(card.getAccountId()) || !entry.getAmount().equals(amount)
                || !Objects.equals(recordedSource, sourceAccountId)) {
            throw new IdempotencyConflictException();
        }
        return new Result(toResponse(entry, card, recordedSource), true);
    }

    private static TopupResponse toResponse(LedgerEntry entry, Card card, UUID sourceAccountId) {
        return new TopupResponse(entry.getOperationId(), card.getId(), entry.getAccountId(), sourceAccountId,
                entry.getAmount().toCents(), entry.getCreatedAt());
    }
}

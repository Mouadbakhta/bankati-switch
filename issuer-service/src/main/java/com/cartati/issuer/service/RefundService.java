package com.cartati.issuer.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.domain.Account;
import com.cartati.issuer.domain.AccountStatus;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.CardType;
import com.cartati.issuer.domain.CreditedAccount;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.domain.Refund;
import com.cartati.issuer.dto.RefundResponse;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.IdempotencyConflictException;
import com.cartati.issuer.exception.TransactionNotFoundException;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.CardRepository;
import com.cartati.issuer.repository.RefundRepository;
import com.cartati.issuer.repository.TransactionLock;

/**
 * Remboursement total ou partiel d'une transaction capturée, idempotent sur le refundId.
 * <ol>
 *   <li>verrou du transactionId : deux remboursements simultanés de la même transaction sont traités l'un après
 *       l'autre, la somme ≤ capturé est donc contrôlée sur un total à jour (jamais dépassée) ;</li>
 *   <li>refundId déjà appliqué : même transaction et même montant → réponse rejouée, sinon 409 ;</li>
 *   <li>compte crédité : celui de la carte ; une virtuelle n'a pas de solde propre (son compte de financement) ;
 *       une prépayée close crédite le compte qui a reçu son solde à la clôture (TRANSFER_IN, clé cardId) ;</li>
 *   <li>mouvement REFUND (clé refundId) + crédit atomique, puis REMBOURSEE si le total capturé est atteint.</li>
 * </ol>
 */
@Service
@Transactional(readOnly = true)
public class RefundService {

    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    private final AuthorizationRepository authorizationRepository;
    private final RefundRepository refundRepository;
    private final CardRepository cardRepository;
    private final AccountRepository accountRepository;
    private final TransactionLock transactionLock;
    private final LedgerWriter ledger;
    private final Clock clock;

    public RefundService(AuthorizationRepository authorizationRepository, RefundRepository refundRepository,
                         CardRepository cardRepository, AccountRepository accountRepository,
                         TransactionLock transactionLock, LedgerWriter ledger, Clock clock) {
        this.authorizationRepository = authorizationRepository;
        this.refundRepository = refundRepository;
        this.cardRepository = cardRepository;
        this.accountRepository = accountRepository;
        this.transactionLock = transactionLock;
        this.ledger = ledger;
        this.clock = clock;
    }

    /** @param replayed vrai si ce refundId avait déjà été appliqué (réponse rejouée) */
    public record Result(RefundResponse response, boolean replayed) {
    }

    @Transactional
    public Result refund(UUID refundId, UUID transactionId, long amountCents) {
        transactionLock.lock(transactionId);
        Money amount = Money.ofCents(amountCents);
        Optional<Refund> existing = refundRepository.findById(refundId);
        if (existing.isPresent()) {
            return replay(existing.get(), transactionId, amount);
        }
        Authorization authorization = authorizationRepository.findById(transactionId)
                .orElseThrow(TransactionNotFoundException::new);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        authorization.refund(amount, now);
        Target target = target(authorization);
        // L'UPDATE du compte (clearAutomatically) détache l'autorisation : save() la fusionne ensuite
        ledger.refund(target.accountId(), amount, refundId, transactionId);
        authorization = authorizationRepository.saveAndFlush(authorization);
        Refund refund = refundRepository.saveAndFlush(
                Refund.create(refundId, authorization, amount, target.accountId(), target.kind(), now));
        log.info("Remboursement de {} MAD ({} / {} MAD capturés) sur {} : {}", amount,
                authorization.getRefundedAmount(), authorization.getCapturedAmount(), target.kind(),
                authorization.getStatus());
        return new Result(RefundResponse.of(refund), false);
    }

    /** Une demande concurrente avec le même refundId a gagné (clé primaire) : rejeu ou conflit. */
    public Result replayAfterRace(UUID refundId, UUID transactionId, long amountCents) {
        Refund refund = refundRepository.findById(refundId).orElseThrow(IdempotencyConflictException::new);
        return replay(refund, transactionId, Money.ofCents(amountCents));
    }

    private static Result replay(Refund refund, UUID transactionId, Money amount) {
        if (!refund.isSameRequest(transactionId, amount)) {
            throw new IdempotencyConflictException();
        }
        log.info("Remboursement déjà appliqué : réponse rejouée");
        return new Result(RefundResponse.of(refund), true);
    }

    private record Target(UUID accountId, CreditedAccount kind) {
    }

    private Target target(Authorization authorization) {
        CardType type = cardRepository.findById(authorization.getCardId()).map(c -> c.getType()).orElse(CardType.CLASSIC);
        Account account = accountRepository.findById(authorization.getAccountId())
                .orElseThrow(AccountNotFoundException::new);
        if (account.getStatus() == AccountStatus.CLOSED) {
            // Prépayée close : son compte est clos (CHECK), l'argent va là où son solde a été viré
            UUID refundAccount = ledger.find(authorization.getCardId(), LedgerEntryType.TRANSFER_IN)
                    .map(entry -> entry.getAccountId())
                    .orElseThrow(() -> new IllegalStateException("Compte clos sans compte de remboursement"));
            return new Target(refundAccount, CreditedAccount.FUNDING_ACCOUNT);
        }
        return new Target(account.getId(), type == CardType.VIRTUAL ? CreditedAccount.FUNDING_ACCOUNT
                : CreditedAccount.CARD_ACCOUNT);
    }
}

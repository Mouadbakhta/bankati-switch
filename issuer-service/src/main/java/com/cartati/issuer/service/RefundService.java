package com.cartati.issuer.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.crypto.CardDigests;
import com.cartati.issuer.domain.Account;
import com.cartati.issuer.domain.AccountStatus;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.CardType;
import com.cartati.issuer.domain.CreditedAccount;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.domain.OperationType;
import com.cartati.issuer.domain.Refund;
import com.cartati.issuer.dto.AuthorizationOperationResponse;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.IdempotencyConflictException;
import com.cartati.issuer.exception.TransactionNotFoundException;
import com.cartati.issuer.idempotency.IdempotentExecutor;
import com.cartati.issuer.idempotency.IdempotentOperation;
import com.cartati.issuer.idempotency.IdempotentResponse;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.CardRepository;
import com.cartati.issuer.repository.RefundRepository;
import com.cartati.issuer.repository.TransactionLock;

/**
 * Remboursement total ou partiel d'une transaction capturée, idempotent sur l'operationId.
 * <ol>
 *   <li>verrou du transactionId : deux remboursements simultanés de la même transaction sont traités l'un après
 *       l'autre, la somme ≤ capturé est donc contrôlée sur un total à jour (jamais dépassée) ;</li>
 *   <li>compte crédité : celui de la carte ; une virtuelle n'a pas de solde propre (son compte de financement) ;
 *       une prépayée close crédite le compte qui a reçu son solde à la clôture (TRANSFER_IN, clé cardId) ;</li>
 *   <li>mouvement REFUND (clé operationId) + crédit atomique, puis REMBOURSEE si le total capturé est atteint.</li>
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
    private final IdempotentExecutor idempotency;
    private final CardDigests digests;
    private final LedgerWriter ledger;
    private final Clock clock;

    public RefundService(AuthorizationRepository authorizationRepository, RefundRepository refundRepository,
                         CardRepository cardRepository, AccountRepository accountRepository,
                         TransactionLock transactionLock, IdempotentExecutor idempotency, CardDigests digests,
                         LedgerWriter ledger, Clock clock) {
        this.authorizationRepository = authorizationRepository;
        this.refundRepository = refundRepository;
        this.cardRepository = cardRepository;
        this.accountRepository = accountRepository;
        this.transactionLock = transactionLock;
        this.idempotency = idempotency;
        this.digests = digests;
        this.ledger = ledger;
        this.clock = clock;
    }

    @Transactional
    public IdempotentResponse refund(UUID transactionId, UUID operationId, long amountCents, String reason) {
        return idempotency.execute(IdempotentOperation.REFUND, operationId.toString(),
                digests.requestHash(transactionId, operationId, amountCents, reason),
                () -> apply(transactionId, operationId, Money.ofCents(amountCents), reason));
    }

    private AuthorizationOperationResponse apply(UUID transactionId, UUID operationId, Money amount, String reason) {
        transactionLock.lock(transactionId);
        Authorization authorization = authorizationRepository.findById(transactionId)
                .orElseThrow(TransactionNotFoundException::new);
        if (refundRepository.existsById(operationId)) {
            // Appliqué avant l'existence des réponses stockées
            throw new IdempotencyConflictException();
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        authorization.refund(amount);
        Target target = target(authorization);
        // L'UPDATE du compte (clearAutomatically) détache l'autorisation : save() la fusionne ensuite
        ledger.refund(target.accountId(), amount, operationId, transactionId);
        authorization = authorizationRepository.saveAndFlush(authorization);
        refundRepository.saveAndFlush(
                Refund.create(operationId, authorization, amount, target.accountId(), target.kind(), reason, now));
        log.info("Remboursement de {} MAD ({} / {} MAD capturés) sur {} : {}", amount,
                authorization.getRefundedAmount(), authorization.getCapturedAmount(), target.kind(),
                authorization.getStatus());
        return AuthorizationOperationResponse.of(OperationType.REFUND, operationId, authorization, now);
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

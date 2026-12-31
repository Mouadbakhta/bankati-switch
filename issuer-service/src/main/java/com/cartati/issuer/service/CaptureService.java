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
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.OperationType;
import com.cartati.issuer.dto.AuthorizationOperationResponse;
import com.cartati.issuer.exception.TransactionNotFoundException;
import com.cartati.issuer.idempotency.IdempotentExecutor;
import com.cartati.issuer.idempotency.IdempotentOperation;
import com.cartati.issuer.idempotency.IdempotentResponse;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.TransactionLock;

/**
 * Capture totale d'une autorisation (débit définitif), idempotente sur l'operationId.
 * <ol>
 *   <li>verrou du transactionId : une capture qui croise un reversal, une annulation ou une autre capture est traitée
 *       avant ou après, jamais pendant ;</li>
 *   <li>AUTORISEE et montant autorisé : mouvement CAPTURE, provision consommée, puis CAPTUREE. La carte n'est pas
 *       relue : expirée, bloquée ou close depuis l'autorisation, elle reste capturable, la provision est posée ;</li>
 *   <li>autre statut : 409 ILLEGAL_TRANSITION ; autre montant : 400 INVALID_AMOUNT.</li>
 * </ol>
 */
@Service
public class CaptureService {

    private static final Logger log = LoggerFactory.getLogger(CaptureService.class);

    private final AuthorizationRepository authorizationRepository;
    private final TransactionLock transactionLock;
    private final IdempotentExecutor idempotency;
    private final CardDigests digests;
    private final LedgerWriter ledger;
    private final Clock clock;

    public CaptureService(AuthorizationRepository authorizationRepository, TransactionLock transactionLock,
                          IdempotentExecutor idempotency, CardDigests digests, LedgerWriter ledger, Clock clock) {
        this.authorizationRepository = authorizationRepository;
        this.transactionLock = transactionLock;
        this.idempotency = idempotency;
        this.digests = digests;
        this.ledger = ledger;
        this.clock = clock;
    }

    @Transactional
    public IdempotentResponse capture(UUID transactionId, UUID operationId, long amountCents) {
        return idempotency.execute(IdempotentOperation.CAPTURE, operationId.toString(),
                digests.requestHash(transactionId, operationId, amountCents),
                () -> apply(transactionId, operationId, Money.ofCents(amountCents)));
    }

    private AuthorizationOperationResponse apply(UUID transactionId, UUID operationId, Money amount) {
        transactionLock.lock(transactionId);
        Authorization authorization = authorizationRepository.findById(transactionId)
                .orElseThrow(TransactionNotFoundException::new);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        authorization.capture(operationId, amount, now);
        // L'UPDATE du compte (clearAutomatically) détache l'autorisation : save() la fusionne ensuite
        ledger.capture(authorization.getAccountId(), amount, transactionId);
        authorization = authorizationRepository.saveAndFlush(authorization);
        log.info("Capture de {} MAD ({})", amount, authorization.getMaskedPan());
        return AuthorizationOperationResponse.of(OperationType.CAPTURE, operationId, authorization, now);
    }
}

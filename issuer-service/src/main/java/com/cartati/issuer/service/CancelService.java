package com.cartati.issuer.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.transaction.IllegalTransitionException;
import com.cartati.issuer.common.transaction.TransactionStatus;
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
 * Annulation demandée par le commerçant, idempotente sur l'operationId : libère la provision d'une autorisation
 * AUTORISEE. À la différence d'un reversal ({@link ReversalService}), la transaction doit exister (pas de pierre
 * tombale) et la réponse HTTP suffit (aucun événement Kafka).
 */
@Service
public class CancelService {

    private static final Logger log = LoggerFactory.getLogger(CancelService.class);

    private final AuthorizationRepository authorizationRepository;
    private final TransactionLock transactionLock;
    private final IdempotentExecutor idempotency;
    private final CardDigests digests;
    private final LedgerWriter ledger;
    private final Clock clock;

    public CancelService(AuthorizationRepository authorizationRepository, TransactionLock transactionLock,
                         IdempotentExecutor idempotency, CardDigests digests, LedgerWriter ledger, Clock clock) {
        this.authorizationRepository = authorizationRepository;
        this.transactionLock = transactionLock;
        this.idempotency = idempotency;
        this.digests = digests;
        this.ledger = ledger;
        this.clock = clock;
    }

    @Transactional
    public IdempotentResponse cancel(UUID transactionId, UUID operationId) {
        return idempotency.execute(IdempotentOperation.CANCEL, operationId.toString(),
                digests.requestHash(transactionId, operationId), () -> apply(transactionId, operationId));
    }

    private AuthorizationOperationResponse apply(UUID transactionId, UUID operationId) {
        transactionLock.lock(transactionId);
        Authorization authorization = authorizationRepository.findById(transactionId)
                .orElseThrow(TransactionNotFoundException::new);
        // EN_ATTENTE → ANNULEE existe aussi, mais seulement pour un reversal
        if (authorization.getStatus() != TransactionStatus.AUTORISEE) {
            throw new IllegalTransitionException(authorization.getStatus(), TransactionStatus.ANNULEE);
        }
        authorization.cancel();
        // L'UPDATE du compte (clearAutomatically) détache l'autorisation : save() la fusionne ensuite
        ledger.release(authorization.getAccountId(), authorization.getAmount(), transactionId);
        authorization = authorizationRepository.saveAndFlush(authorization);
        log.info("Annulation : provision de {} MAD libérée ({})", authorization.getAmount(),
                authorization.getMaskedPan());
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        return AuthorizationOperationResponse.of(OperationType.CANCEL, operationId, authorization, now);
    }
}

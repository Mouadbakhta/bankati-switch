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
import com.cartati.issuer.common.transaction.IllegalTransitionException;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.dto.CaptureResponse;
import com.cartati.issuer.exception.IdempotencyConflictException;
import com.cartati.issuer.exception.TransactionNotFoundException;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.TransactionLock;

/**
 * Capture d'une autorisation (débit définitif), idempotente sur le transactionId.
 * <ol>
 *   <li>verrou du transactionId : une capture qui croise un reversal, une autre capture ou un remboursement est
 *       traitée avant ou après, jamais pendant ;</li>
 *   <li>AUTORISEE : montant ≤ autorisé (sinon 422), mouvements CAPTURE (+ RELEASE du reliquat) et UPDATE
 *       conditionnel du compte, puis CAPTUREE. La carte n'est pas relue : une carte expirée, bloquée ou close
 *       depuis l'autorisation reste capturable, la provision est déjà posée ;</li>
 *   <li>déjà capturée : même montant → réponse rejouée, autre montant → 409 IDEMPOTENCY_CONFLICT ;</li>
 *   <li>autre statut : 409 TRANSITION_INTERDITE ; inconnue : 404 TRANSACTION_INCONNUE.</li>
 * </ol>
 */
@Service
@Transactional(readOnly = true)
public class CaptureService {

    private static final Logger log = LoggerFactory.getLogger(CaptureService.class);

    private final AuthorizationRepository authorizationRepository;
    private final TransactionLock transactionLock;
    private final LedgerWriter ledger;
    private final Clock clock;

    public CaptureService(AuthorizationRepository authorizationRepository, TransactionLock transactionLock,
                          LedgerWriter ledger, Clock clock) {
        this.authorizationRepository = authorizationRepository;
        this.transactionLock = transactionLock;
        this.ledger = ledger;
        this.clock = clock;
    }

    /** @param replayed vrai si la transaction était déjà capturée de ce montant (réponse rejouée) */
    public record Result(CaptureResponse response, boolean replayed) {
    }

    @Transactional
    public Result capture(UUID transactionId, long amountCents) {
        transactionLock.lock(transactionId);
        Money amount = Money.ofCents(amountCents);
        Authorization authorization = authorizationRepository.findById(transactionId)
                .orElseThrow(TransactionNotFoundException::new);
        if (authorization.isCaptured()) {
            if (!authorization.getCapturedAmount().equals(amount)) {
                throw new IdempotencyConflictException();
            }
            log.info("Capture déjà faite ({} MAD) : réponse rejouée", amount);
            return new Result(toResponse(authorization), true);
        }
        if (authorization.getStatus() != TransactionStatus.AUTORISEE) {
            throw new IllegalTransitionException(authorization.getStatus(), TransactionStatus.CAPTUREE);
        }
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Money held = authorization.getAmount();
        Money released = authorization.capture(amount, now);
        // L'UPDATE du compte (clearAutomatically) détache l'autorisation : save() la fusionne ensuite
        ledger.capture(authorization.getAccountId(), held, amount, transactionId);
        authorization = authorizationRepository.saveAndFlush(authorization);
        log.info("Capture de {} MAD sur {} MAD autorisés ({}), reliquat libéré {} MAD", amount, held,
                authorization.getMaskedPan(), released);
        return new Result(toResponse(authorization), false);
    }

    private static CaptureResponse toResponse(Authorization authorization) {
        return new CaptureResponse(authorization.getTransactionId(), authorization.getStatus(),
                authorization.getCapturedAmount().toCents(), authorization.getCapturedAt());
    }
}

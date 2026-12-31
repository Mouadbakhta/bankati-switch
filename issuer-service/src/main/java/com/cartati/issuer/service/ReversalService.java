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

import com.cartati.issuer.common.transaction.IllegalTransitionException;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.ReversalReason;
import com.cartati.issuer.domain.ReversalTombstone;
import com.cartati.issuer.dto.ReversalResponse;
import com.cartati.issuer.event.IssuerEvents;
import com.cartati.issuer.event.ReversalResult;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.ReversalTombstoneRepository;
import com.cartati.issuer.repository.TransactionLock;

/**
 * Reversal d'une autorisation (timeout du switch, réponse perdue, annulation commerçant), idempotent. Même
 * traitement que la demande arrive par Kafka ({@code payment.reversal}) ou par HTTP ({@code POST /reversals}).
 * <ol>
 *   <li>verrou du transactionId : un reversal qui croise son autorisation est traité avant ou après elle, jamais
 *       pendant ;</li>
 *   <li>transaction inconnue : pierre tombale ; l'autorisation qui arriverait ensuite est refusée sans débit ;</li>
 *   <li>AUTORISEE : mouvement RELEASE (unique par transaction) + UPDATE conditionnel du compte, puis ANNULEE ;</li>
 *   <li>EN_ATTENTE (OTP jamais saisi) : ANNULEE, rien à libérer ; REFUSEE : rien à faire ; ANNULEE : doublon ;</li>
 *   <li>CAPTUREE ou REMBOURSEE : 409 TRANSITION_INTERDITE (il faut un remboursement).</li>
 * </ol>
 * Chaque issue publie un accusé {@code PaymentStatusChanged} (source ISSUER) dans la même transaction.
 */
@Service
@Transactional(readOnly = true)
public class ReversalService {

    private static final Logger log = LoggerFactory.getLogger(ReversalService.class);

    private final AuthorizationRepository authorizationRepository;
    private final ReversalTombstoneRepository tombstoneRepository;
    private final TransactionLock transactionLock;
    private final LedgerWriter ledger;
    private final IssuerEvents events;
    private final Clock clock;

    public ReversalService(AuthorizationRepository authorizationRepository,
                           ReversalTombstoneRepository tombstoneRepository, TransactionLock transactionLock,
                           LedgerWriter ledger, IssuerEvents events, Clock clock) {
        this.authorizationRepository = authorizationRepository;
        this.tombstoneRepository = tombstoneRepository;
        this.transactionLock = transactionLock;
        this.ledger = ledger;
        this.events = events;
        this.clock = clock;
    }

    /** @param amount montant annoncé par l'appelant (facultatif, informatif : la provision posée fait foi) */
    @Transactional
    public ReversalResponse reverse(UUID transactionId, ReversalReason reason, Long amount) {
        transactionLock.lock(transactionId);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Optional<Authorization> found = authorizationRepository.findById(transactionId);
        if (found.isEmpty()) {
            return tombstone(transactionId, reason, amount, now);
        }
        Authorization authorization = found.get();
        TransactionStatus before = authorization.getStatus();
        ReversalResult result = switch (before) {
            case ANNULEE -> ReversalResult.ALREADY_REVERSED;
            case REFUSEE -> ReversalResult.NOTHING_TO_RELEASE;
            case EN_ATTENTE -> {
                authorization.cancel(now);
                authorizationRepository.saveAndFlush(authorization);
                yield ReversalResult.NOTHING_TO_RELEASE;
            }
            case AUTORISEE -> {
                // L'UPDATE du compte (clearAutomatically) détache l'autorisation : save() la fusionne ensuite
                ledger.release(authorization.getAccountId(), authorization.getAmount(), transactionId);
                authorization.cancel(now);
                authorization = authorizationRepository.saveAndFlush(authorization);
                yield ReversalResult.RELEASED;
            }
            case CAPTUREE, REMBOURSEE -> throw new IllegalTransitionException(before, TransactionStatus.ANNULEE);
        };
        if (amount != null && amount != authorization.getAmount().toCents()) {
            log.warn("Reversal {} : montant annoncé {} différent de l'autorisation ({}), la provision fait foi",
                    transactionId, amount, authorization.getAmount().toCents());
        }
        log.info("Reversal {} ({}) : {} → {} [{}]", transactionId, reason, before, authorization.getStatus(), result);
        events.reversalProcessed(transactionId, result, authorization.getStatus(), authorization.getRefusalCode(),
                authorization.getAmount().toCents(), authorization.getCurrency(), now);
        return new ReversalResponse(transactionId, result, authorization.getStatus(), now);
    }

    private ReversalResponse tombstone(UUID transactionId, ReversalReason reason, Long amount, Instant now) {
        ReversalResult result;
        if (tombstoneRepository.existsById(transactionId)) {
            result = ReversalResult.ALREADY_REVERSED;
        } else {
            tombstoneRepository.saveAndFlush(ReversalTombstone.create(transactionId, reason.name(), now));
            result = ReversalResult.TOMBSTONED;
            log.warn("Reversal {} ({}) reçu avant l'autorisation : pierre tombale posée", transactionId, reason);
        }
        events.reversalProcessed(transactionId, result, TransactionStatus.ANNULEE, null, amount, null, now);
        return new ReversalResponse(transactionId, result, TransactionStatus.ANNULEE, now);
    }
}

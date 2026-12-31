package com.cartati.issuer.service;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.domain.LedgerEntry;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.dto.DepositRequest;
import com.cartati.issuer.dto.DepositResponse;
import com.cartati.issuer.exception.IdempotencyConflictException;
import com.cartati.issuer.mapper.CardholderMapper;

/**
 * Versement au guichet, idempotent sur {@code depositId} : la même requête reçue deux fois (ou en parallèle)
 * ne crédite qu'une fois et produit la même réponse ; la même clé pour une autre requête : 409.
 */
@Service
public class DepositService {

    private static final Logger log = LoggerFactory.getLogger(DepositService.class);

    private final LedgerWriter ledgerWriter;
    private final CardholderMapper mapper;

    public DepositService(LedgerWriter ledgerWriter, CardholderMapper mapper) {
        this.ledgerWriter = ledgerWriter;
        this.mapper = mapper;
    }

    /** Résultat d'un versement ; {@code replayed} : réponse d'une requête déjà traitée. */
    public record Result(DepositResponse response, boolean replayed) {
    }

    /**
     * Hors transaction (NOT_SUPPORTED) : chaque tentative d'écriture a sa propre transaction dans
     * {@link LedgerWriter}, qui est annulée en entier en cas de doublon ; on relit alors le mouvement gagnant.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Result deposit(UUID accountId, DepositRequest request) {
        Money amount = Money.ofCents(request.amount());
        var existing = ledgerWriter.find(request.depositId(), LedgerEntryType.DEPOSIT);
        if (existing.isPresent()) {
            return replay(existing.get(), accountId, amount);
        }
        try {
            LedgerEntry entry = ledgerWriter.deposit(accountId, amount, request.depositId());
            log.info("Versement {} de {} MAD sur le compte {}", request.depositId(), amount, accountId);
            return new Result(mapper.toDepositResponse(entry), false);
        } catch (DataIntegrityViolationException e) {
            LedgerEntry winner = ledgerWriter.find(request.depositId(), LedgerEntryType.DEPOSIT)
                    .orElseThrow(() -> e);
            return replay(winner, accountId, amount);
        }
    }

    private Result replay(LedgerEntry entry, UUID accountId, Money amount) {
        if (!entry.getAccountId().equals(accountId) || !entry.getAmount().equals(amount)) {
            throw new IdempotencyConflictException();
        }
        return new Result(mapper.toDepositResponse(entry), true);
    }
}

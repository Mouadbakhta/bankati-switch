package com.cartati.issuer.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.cartati.issuer.common.money.Money;

/**
 * Mouvement du grand livre, immuable. Un seul mouvement par opération et par type (contrainte
 * {@code uk_ledger_operation}) : c'est elle qui rend un versement, une provision ou un remboursement idempotents.
 */
@Entity
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entry_type", nullable = false, length = 20, updatable = false)
    private LedgerEntryType type;

    /** Toujours positif, en centimes : le sens du mouvement est donné par le type. */
    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(name = "operation_id", nullable = false, updatable = false)
    private UUID operationId;

    @Column(name = "transaction_id", updatable = false)
    private UUID transactionId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {
        // requis par JPA
    }

    public static LedgerEntry record(UUID accountId, LedgerEntryType type, Money amount, UUID operationId,
                                     UUID transactionId) {
        Objects.requireNonNull(amount, "amount");
        if (!amount.isPositive()) {
            throw new IllegalArgumentException("Un mouvement du ledger a un montant strictement positif");
        }
        LedgerEntry entry = new LedgerEntry();
        entry.id = UUID.randomUUID();
        entry.accountId = Objects.requireNonNull(accountId, "accountId");
        entry.type = Objects.requireNonNull(type, "type");
        entry.amount = amount.toCents();
        entry.operationId = Objects.requireNonNull(operationId, "operationId");
        entry.transactionId = transactionId;
        entry.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return entry;
    }

    public static LedgerEntry deposit(UUID accountId, Money amount, UUID depositId) {
        return record(accountId, LedgerEntryType.DEPOSIT, amount, depositId, null);
    }

    public UUID getId() {
        return id;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public LedgerEntryType getType() {
        return type;
    }

    public Money getAmount() {
        return Money.ofCents(amount);
    }

    public UUID getOperationId() {
        return operationId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}

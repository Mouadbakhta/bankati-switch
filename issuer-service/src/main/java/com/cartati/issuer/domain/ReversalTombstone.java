package com.cartati.issuer.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Pierre tombale : un reversal est arrivé AVANT l'autorisation qu'il annule (timeout côté switch, puis demande
 * retardée). L'autorisation qui arrive ensuite avec ce {@code transactionId} est refusée sans débit.
 * Posée par le traitement des reversals (lot L10).
 */
@Entity
@Table(name = "reversal_tombstones")
public class ReversalTombstone {

    @Id
    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(nullable = false, length = 30, updatable = false)
    private String reason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ReversalTombstone() {
        // requis par JPA
    }

    public static ReversalTombstone create(UUID transactionId, String reason, Instant now) {
        ReversalTombstone tombstone = new ReversalTombstone();
        tombstone.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        tombstone.reason = Objects.requireNonNull(reason, "reason");
        tombstone.createdAt = now.truncatedTo(ChronoUnit.MICROS);
        return tombstone;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public String getReason() {
        return reason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}

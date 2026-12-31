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
import com.cartati.issuer.common.transaction.TransactionStatus;

/** Remboursement appliqué, identifié par le {@code refundId} de l'acquéreur (clé primaire = idempotence). Immuable. */
@Entity
@Table(name = "refunds")
public class Refund {

    @Id
    @Column(name = "refund_id")
    private UUID refundId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(name = "refunded_total", nullable = false, updatable = false)
    private long refundedTotal;

    @Enumerated(EnumType.STRING)
    @Column(name = "status_after", nullable = false, length = 20, updatable = false)
    private TransactionStatus statusAfter;

    @Enumerated(EnumType.STRING)
    @Column(name = "credited_account", nullable = false, length = 20, updatable = false)
    private CreditedAccount creditedAccount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Refund() {
        // requis par JPA
    }

    public static Refund create(UUID refundId, Authorization authorization, Money amount, UUID accountId,
                                CreditedAccount creditedAccount, Instant now) {
        Refund refund = new Refund();
        refund.refundId = Objects.requireNonNull(refundId, "refundId");
        refund.transactionId = authorization.getTransactionId();
        refund.accountId = Objects.requireNonNull(accountId, "accountId");
        refund.amount = amount.toCents();
        refund.refundedTotal = authorization.getRefundedAmount().toCents();
        refund.statusAfter = authorization.getStatus();
        refund.creditedAccount = Objects.requireNonNull(creditedAccount, "creditedAccount");
        refund.createdAt = now.truncatedTo(ChronoUnit.MICROS);
        return refund;
    }

    /** Même refundId : est-ce la même demande (sinon 409 IDEMPOTENCY_CONFLICT) ? */
    public boolean isSameRequest(UUID otherTransactionId, Money otherAmount) {
        return transactionId.equals(otherTransactionId) && amount == otherAmount.toCents();
    }

    public UUID getRefundId() { return refundId; }
    public UUID getTransactionId() { return transactionId; }
    public UUID getAccountId() { return accountId; }
    public Money getAmount() { return Money.ofCents(amount); }
    public Money getRefundedTotal() { return Money.ofCents(refundedTotal); }
    public TransactionStatus getStatusAfter() { return statusAfter; }
    public CreditedAccount getCreditedAccount() { return creditedAccount; }
    public Instant getCreatedAt() { return createdAt; }
}

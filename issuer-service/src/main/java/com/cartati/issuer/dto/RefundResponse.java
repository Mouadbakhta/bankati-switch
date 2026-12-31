package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.CreditedAccount;
import com.cartati.issuer.domain.Refund;

/** Réponse de {@code POST /api/issuer/refunds} (contrat RefundResponse). Montants en centimes. */
public record RefundResponse(UUID refundId, UUID transactionId, long amount, long refundedTotal,
                             TransactionStatus status, CreditedAccount creditedAccount, Instant refundedAt) {

    public static RefundResponse of(Refund refund) {
        return new RefundResponse(refund.getRefundId(), refund.getTransactionId(), refund.getAmount().toCents(),
                refund.getRefundedTotal().toCents(), refund.getStatusAfter(), refund.getCreditedAccount(),
                refund.getCreatedAt());
    }
}

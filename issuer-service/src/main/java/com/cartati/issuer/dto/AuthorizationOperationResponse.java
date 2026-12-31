package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.OperationType;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Réponse à une capture, une annulation ou un remboursement (contrat ABC, section 5.3). Montants en centimes. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record AuthorizationOperationResponse(
        UUID transactionId,
        UUID operationId,
        OperationType operationType,
        TransactionStatus status,
        RefusalCode declineCode,
        long capturedAmount,
        long refundedAmount,
        Instant processedAt
) {

    public static AuthorizationOperationResponse of(OperationType type, UUID operationId, Authorization authorization,
                                                    Instant processedAt) {
        return new AuthorizationOperationResponse(authorization.getTransactionId(), operationId, type,
                authorization.getStatus(), authorization.getRefusalCode(), authorization.getCapturedAmount().toCents(),
                authorization.getRefundedAmount().toCents(), processedAt);
    }
}

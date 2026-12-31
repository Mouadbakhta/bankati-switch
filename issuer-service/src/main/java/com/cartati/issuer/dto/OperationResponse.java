package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.Channel;
import com.cartati.issuer.domain.PendingReason;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Opération de paiement vue par le porteur (contrat : Operation) : une ligne par transactionId, avec le
 * commerçant et l'état courant (autorisé, capturé, remboursé). Montants en centimes, PAN masqué.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OperationResponse(
        UUID transactionId,
        String type,
        TransactionStatus status,
        RefusalCode refusalCode,
        PendingReason pendingReason,
        long amount,
        long capturedAmount,
        long refundedAmount,
        String currency,
        String merchantId,
        String merchantName,
        String maskedPan,
        UUID cardId,
        Channel channel,
        Instant createdAt,
        Instant capturedAt
) {

    public static final String PAYMENT = "PAYMENT";
}

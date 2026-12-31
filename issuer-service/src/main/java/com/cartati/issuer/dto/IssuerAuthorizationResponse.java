package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.DeclineDetail;
import com.cartati.issuer.domain.PendingReason;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Décision envoyée au switch (contrat ABC, section 5.1) : tous les champs sont toujours présents, {@code null} quand
 * ils ne s'appliquent pas.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record IssuerAuthorizationResponse(
        UUID transactionId,
        TransactionStatus status,
        RefusalCode declineCode,
        DeclineDetail declineDetail,
        PendingReason pendingReason,
        Integer otpAttemptsRemaining,
        String maskedPan,
        String issuerId,
        Instant decidedAt
) {
}

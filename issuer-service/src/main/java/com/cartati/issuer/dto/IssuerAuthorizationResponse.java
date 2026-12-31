package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.PendingReason;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Décision envoyée au switch (contrat : IssuerAuthorizationResponse). {@code refusalCode} si et seulement si
 * REFUSEE, {@code authorizationCode} si AUTORISEE, {@code pendingReason} + OTP si EN_ATTENTE. PAN masqué.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record IssuerAuthorizationResponse(
        UUID transactionId,
        TransactionStatus status,
        RefusalCode refusalCode,
        PendingReason pendingReason,
        String authorizationCode,
        long amount,
        String maskedPan,
        Instant otpExpiresAt,
        Integer otpAttemptsLeft,
        Instant respondedAt
) {
}

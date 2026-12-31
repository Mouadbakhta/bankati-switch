package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.domain.ReversalReason;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Corps de {@code POST /api/issuer/reversals} (contrat ReversalRequest). Montant facultatif, en centimes. */
public record ReversalRequest(
        @NotNull UUID transactionId,
        @NotNull ReversalReason reason,
        @Positive Long amount,
        @NotNull Instant requestedAt
) {
}

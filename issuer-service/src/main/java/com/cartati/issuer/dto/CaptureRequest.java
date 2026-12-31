package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Corps de {@code POST /api/issuer/captures} (contrat CaptureRequest). Montant en centimes. */
public record CaptureRequest(
        @NotNull UUID transactionId,
        @NotNull @Positive Long amount
) {
}

package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Remboursement total ou partiel, en centimes ; motif facultatif. */
public record RefundRequest(@NotNull UUID operationId, @NotNull @Positive Long amount, @Size(max = 255) String reason) {
}

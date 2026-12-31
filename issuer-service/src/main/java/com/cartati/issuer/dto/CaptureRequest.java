package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Capture totale : {@code amount} est le montant autorisé, en centimes. */
public record CaptureRequest(@NotNull UUID operationId, @NotNull @Positive Long amount) {
}

package com.cartati.issuer.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Plafonds en centimes. */
public record CardLimitsRequest(
        @NotNull @Positive Long dailyLimit,
        @NotNull @Positive Long monthlyLimit
) {
}

package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Émission d'une carte classique sur un compte. Plafonds en centimes ; absents : défauts de la banque. */
public record IssueCardRequest(
        @NotNull UUID accountId,
        @Positive Long dailyLimit,
        @Positive Long monthlyLimit
) {
}

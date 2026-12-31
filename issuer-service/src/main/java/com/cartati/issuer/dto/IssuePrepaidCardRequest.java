package com.cartati.issuer.dto;

import java.util.UUID;

import com.cartati.issuer.domain.KycLevel;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Émission d'une prépayée : un compte PREPAID vide est ouvert pour elle. Niveau KYC absent : BASIC.
 * Plafonds d'utilisation en centimes ; absents : défauts de la banque.
 */
public record IssuePrepaidCardRequest(
        @NotNull UUID cardholderId,
        KycLevel kycLevel,
        @Positive Long dailyLimit,
        @Positive Long monthlyLimit
) {
}

package com.cartati.issuer.dto;

import com.cartati.issuer.domain.KycLevel;

import jakarta.validation.constraints.NotNull;

/** Nouveau niveau KYC d'un compte prépayé (fixe son plafond de solde). */
public record KycRequest(@NotNull KycLevel kycLevel) {
}

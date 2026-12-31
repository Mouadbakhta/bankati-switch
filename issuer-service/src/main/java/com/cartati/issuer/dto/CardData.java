package com.cartati.issuer.dto;

import com.cartati.issuer.common.card.Luhn;
import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Données de la carte reçues du switch (contrat : card). Le PAN n'est reçu en clair qu'ici ; il n'est jamais stocké
 * ni journalisé, et {@link #toString()} ne le montre pas (ni le CVV).
 */
public record CardData(
        @NotNull @Pattern(regexp = "^[0-9]{13,19}$") String pan,
        @NotNull @Min(1) @Max(12) Integer expiryMonth,
        @NotNull @Min(1000) @Max(9999) Integer expiryYear,
        @Pattern(regexp = "^[0-9]{3,4}$") String cvv
) {

    @JsonIgnore
    @AssertTrue(message = "la clé de Luhn du PAN est fausse")
    public boolean isPanChecksumValid() {
        return pan == null || Luhn.isValid(pan);
    }

    @Override
    public String toString() {
        return "CardData[pan=***, expiry=" + expiryMonth + "/" + expiryYear + ", cvv=***]";
    }
}

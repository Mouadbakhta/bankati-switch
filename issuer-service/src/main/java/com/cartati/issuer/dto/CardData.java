package com.cartati.issuer.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Données de la carte reçues du switch (contrat : CardData). Le PAN n'est reçu en clair qu'ici ; il n'est
 * jamais stocké ni journalisé, et {@link #toString()} ne le montre pas (ni le CVV).
 */
public record CardData(
        @NotNull @Pattern(regexp = "^[0-9]{13,19}$") String pan,
        @NotNull @Min(1) @Max(12) Integer expiryMonth,
        @NotNull @Min(2000) @Max(2099) Integer expiryYear,
        @Pattern(regexp = "^[0-9]{3,4}$") String cvv
) {

    @Override
    public String toString() {
        return "CardData[pan=***, expiry=" + expiryMonth + "/" + expiryYear + ", cvv=***]";
    }
}

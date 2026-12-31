package com.cartati.issuer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Commerçant (contrat : merchant). {@code country} : ISO 3166-1 alpha-2 ; {@code categoryCode} : 4 chiffres. */
public record MerchantData(
        @NotBlank @Size(max = 64) String merchantId,
        @NotNull @Pattern(regexp = "^[A-Z]{2}$") String country,
        @NotNull @Pattern(regexp = "^[0-9]{4}$") String categoryCode
) {
}

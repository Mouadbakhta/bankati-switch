package com.cardflow.switchservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record MerchantDto(
        @NotBlank String merchantId,
        @NotBlank @Pattern(regexp = "[A-Z]{2}") String country,
        @NotBlank @Pattern(regexp = "[0-9]{4}") String categoryCode
) {
}
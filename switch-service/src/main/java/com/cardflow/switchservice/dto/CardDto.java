package com.cardflow.switchservice.dto;

import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.CreditCardNumber;

public record CardDto(
        @NotBlank
        @Pattern(regexp = "[0-9]{13,19}")
        @CreditCardNumber
        String pan,

        @NotNull @Min(1) @Max(12) Integer expiryMonth,

        @NotNull @Min(1000) @Max(9999) Integer expiryYear,

        @Pattern(regexp = "[0-9]{3,4}") String cvv
) {
    @Override
    public String toString() {
        return "CardDto[REDACTED]";
    }
}
package com.cardflow.switchservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record WalletDto(
        @NotBlank String token,
        @NotBlank String cryptogram,
        @NotNull Long atc
) {
    @Override
    public String toString() {
        return "WalletDto[REDACTED]";
    }
}
package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Code saisi par le porteur. Jamais journalisé : {@link #toString()} le masque. */
public record OtpVerifyRequest(
        @NotNull UUID transactionId,
        @NotNull @Pattern(regexp = "^[0-9]{6}$") String otp
) {

    @Override
    public String toString() {
        return "OtpVerifyRequest[transactionId=" + transactionId + ", otp=******]";
    }
}

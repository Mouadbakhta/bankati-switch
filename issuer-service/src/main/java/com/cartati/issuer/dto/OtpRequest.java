package com.cartati.issuer.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Code saisi par le porteur. Jamais journalisé : {@link #toString()} le masque. */
public record OtpRequest(@NotNull @Pattern(regexp = "^[0-9]{6}$") String otp) {

    @Override
    public String toString() {
        return "OtpRequest[otp=******]";
    }
}

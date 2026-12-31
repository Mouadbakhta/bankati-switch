package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** (Ré)envoi d'un OTP pour une autorisation en attente. */
public record OtpChallengeRequest(@NotNull UUID transactionId) {
}

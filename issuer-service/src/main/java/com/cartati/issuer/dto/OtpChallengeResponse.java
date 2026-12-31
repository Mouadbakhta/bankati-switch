package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

/** OTP envoyé : sa date d'expiration et les essais restants (jamais le code). */
public record OtpChallengeResponse(UUID transactionId, Instant otpExpiresAt, int otpAttemptsLeft) {
}

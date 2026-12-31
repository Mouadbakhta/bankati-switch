package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

/** Token du portefeuille (contrat : WalletToken). Jamais le PAN complet. */
public record WalletTokenResponse(
        String token,
        UUID cardId,
        String deviceId,
        String maskedPan,
        String status,
        Instant createdAt
) {
}

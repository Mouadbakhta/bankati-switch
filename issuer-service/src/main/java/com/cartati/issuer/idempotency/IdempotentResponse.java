package com.cartati.issuer.idempotency;

/**
 * Réponse à une demande idempotente.
 *
 * @param body     JSON, identique octet pour octet à chaque rejeu
 * @param replayed vrai si la demande avait déjà été traitée
 */
public record IdempotentResponse(int status, String body, boolean replayed) {
}

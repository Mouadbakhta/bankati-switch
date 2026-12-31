package com.cartati.issuer.event;

/**
 * Résultat d'un reversal (contrats issuer.yaml et events.yaml) : RELEASED (provision libérée), ALREADY_REVERSED
 * (doublon), NOTHING_TO_RELEASE (REFUSEE, ou OTP jamais saisi et désormais ANNULEE), TOMBSTONED (transaction
 * inconnue : pierre tombale).
 */
public enum ReversalResult {
    RELEASED, ALREADY_REVERSED, NOTHING_TO_RELEASE, TOMBSTONED
}

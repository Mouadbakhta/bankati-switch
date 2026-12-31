package com.cartati.issuer.event;

/**
 * Résultat d'un reversal (accusé payment.status) : RELEASED (provision libérée), ALREADY_REVERSED
 * (doublon), NOTHING_TO_RELEASE (REFUSEE, ou OTP jamais saisi et désormais ANNULEE), TOMBSTONED (transaction
 * inconnue : pierre tombale).
 */
public enum ReversalResult {
    RELEASED, ALREADY_REVERSED, NOTHING_TO_RELEASE, TOMBSTONED
}

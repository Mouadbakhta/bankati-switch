package com.cartati.issuer.domain;

/** Précision d'un refus (contrat : {@code declineDetail}), informative. */
public enum DeclineDetail {
    INVALID_CVV, INVALID_EXPIRY, MERCHANT_NOT_ALLOWED, REVERSAL_ALREADY_RECEIVED
}

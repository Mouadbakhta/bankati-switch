package com.cartati.issuer.domain;

/** Pourquoi une autorisation est EN_ATTENTE chez l'émetteur : seulement l'OTP (ISSUER_TIMEOUT est posé par A/B). */
public enum PendingReason {
    OTP_REQUIRED
}

package com.cartati.issuer.domain;

/** Motif d'un reversal (contrats issuer.yaml et events.yaml). */
public enum ReversalReason {
    /** Le switch n'a pas eu la réponse de l'émetteur dans son budget (5 s). */
    ISSUER_TIMEOUT,
    /** Réponse perdue entre le switch et l'acquéreur. */
    LOST_RESPONSE,
    /** Annulation demandée par le commerçant (lot L13). */
    MERCHANT_CANCEL
}

package com.cartati.issuer.domain;

/**
 * Produit carte : CLASSIC (débit du compte courant), PREPAID (son propre solde rechargeable), VIRTUAL (temporaire,
 * débite son compte de financement).
 */
public enum CardType {
    CLASSIC, PREPAID, VIRTUAL
}

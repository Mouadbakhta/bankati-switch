package com.cartati.issuer.domain;

/**
 * Niveau de connaissance du client d'une prépayée, qui fixe le plafond de solde (cartati.issuer.prepaid) :
 * BASIC (téléphone seulement), VERIFIED (pièce d'identité contrôlée), FULL (dossier complet).
 */
public enum KycLevel {
    BASIC, VERIFIED, FULL
}

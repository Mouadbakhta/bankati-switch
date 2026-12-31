package com.cartati.issuer.reconciliation;

/**
 * MANQUANT_CHEZ_EMETTEUR : ligne du fichier sans opération chez l'émetteur ; MANQUANT_DANS_FICHIER : opération de
 * l'émetteur absente du fichier ; MONTANT_DIFFERENT : présente des deux côtés avec deux montants.
 */
public enum DiscrepancyType {
    MANQUANT_CHEZ_EMETTEUR,
    MANQUANT_DANS_FICHIER,
    MONTANT_DIFFERENT
}

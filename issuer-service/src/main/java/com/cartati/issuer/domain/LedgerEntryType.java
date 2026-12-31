package com.cartati.issuer.domain;

/**
 * Nature d'un mouvement du grand livre.
 * DEPOSIT : versement au guichet (agent) · HOLD : provision posée par une autorisation · RELEASE : provision
 * libérée (reversal, annulation, reliquat de capture) · CAPTURE : débit définitif · REFUND : remboursement ·
 * TOPUP : recharge d'une carte prépayée · TRANSFER_OUT / TRANSFER_IN : les deux côtés d'un virement interne
 * (compte courant qui finance une recharge, solde d'une prépayée remboursé à sa clôture).
 */
public enum LedgerEntryType {
    DEPOSIT, HOLD, RELEASE, CAPTURE, REFUND, TOPUP, TRANSFER_OUT, TRANSFER_IN
}

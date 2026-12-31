package com.cartati.issuer.domain;

/**
 * Compte crédité par un remboursement (contrat RefundResponse) : CARD_ACCOUNT (compte de la carte) ou
 * FUNDING_ACCOUNT (compte de financement d'une virtuelle, ou compte de remboursement d'une prépayée close).
 */
public enum CreditedAccount {
    CARD_ACCOUNT, FUNDING_ACCOUNT
}

package com.cartati.issuer.domain;

/** OPEN : utilisable · CLOSED : clôturé, solde et provisions à zéro (contrainte ck_accounts_closed). */
public enum AccountStatus {
    OPEN, CLOSED
}

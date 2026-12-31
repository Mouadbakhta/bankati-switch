package com.cartati.issuer.domain;

/** CURRENT : compte courant du porteur · PREPAID : solde propre d'une carte prépayée (plafonné par le KYC). */
public enum AccountType {
    CURRENT, PREPAID
}

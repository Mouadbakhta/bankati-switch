package com.cartati.issuer.domain;

/**
 * ACTIVE : utilisable · BLOCKED : toute autorisation est refusée avec CARTE_BLOQUEE · USED : virtuelle à usage
 * unique déjà consommée, refusée avec CARTE_EXPIREE · CLOSED : clôturée (prépayée remboursée, virtuelle révoquée),
 * définitif, refusée avec CARTE_BLOQUEE.
 */
public enum CardStatus {
    ACTIVE, BLOCKED, USED, CLOSED
}

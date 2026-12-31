package com.cartati.issuer.domain;

/**
 * Usage d'une carte virtuelle : SINGLE_USE (consommée par la première autorisation accordée, statut USED) ou
 * DURATION (utilisable jusqu'à sa fin de validité, quelques heures).
 */
public enum VirtualUsage {
    SINGLE_USE, DURATION
}

package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Recharge d'une prépayée.
 *
 * @param topupId         clé d'idempotence générée par l'appelant : la même recharge renvoyée ne crédite qu'une fois
 * @param amount          en centimes
 * @param sourceAccountId compte courant du porteur à débiter ; absent : espèces au guichet (agent seulement)
 */
public record TopupRequest(
        @NotNull UUID topupId,
        @NotNull @Positive Long amount,
        UUID sourceAccountId
) {
}

package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Versement au guichet.
 *
 * @param depositId clé d'idempotence générée par l'appelant : renvoyer la même requête ne crédite qu'une fois
 * @param amount    en centimes ({@code 12.5} est refusé : 400 MALFORMED_REQUEST)
 */
public record DepositRequest(
        @NotNull UUID depositId,
        @NotNull @Positive Long amount
) {
}

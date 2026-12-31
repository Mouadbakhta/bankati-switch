package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Identique à chaque rejeu de la même requête (construite depuis le mouvement du ledger, pas depuis le solde). */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record DepositResponse(
        UUID depositId,
        UUID accountId,
        long amount,
        Instant depositedAt
) {
}

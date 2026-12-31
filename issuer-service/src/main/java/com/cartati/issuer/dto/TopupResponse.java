package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Identique à chaque rejeu de la même recharge (construite depuis le ledger). Montant en centimes. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TopupResponse(
        UUID topupId,
        UUID cardId,
        UUID accountId,
        UUID sourceAccountId,
        long amount,
        Instant toppedUpAt
) {
}

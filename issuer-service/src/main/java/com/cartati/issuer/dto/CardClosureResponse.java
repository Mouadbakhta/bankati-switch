package com.cartati.issuer.dto;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Carte clôturée et solde remboursé (centimes, 0 si rien à rembourser) ; identique à chaque rejeu. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CardClosureResponse(
        CardResponse card,
        long refundedAmount,
        UUID refundAccountId
) {
}

package com.cartati.issuer.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** État actuel d'une autorisation (contrat ABC, section 5.4) : les champs de la décision, plus les montants. */
public record AuthorizationStateResponse(
        @JsonUnwrapped IssuerAuthorizationResponse decision,
        long capturedAmount,
        long refundedAmount
) {
}

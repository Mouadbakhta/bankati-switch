package com.cartati.issuer.dto;

import java.util.UUID;

/**
 * PAN complet d'une carte, affiché au porteur après ré-authentification (contrat : RevealedCard). Envoyé avec
 * {@code Cache-Control: no-store} ; jamais de CVV (non stocké). {@code toString} masque le PAN.
 */
public record RevealedCardResponse(
        UUID cardId,
        String pan,
        int expiryMonth,
        int expiryYear
) {

    @Override
    public String toString() {
        return "RevealedCardResponse[cardId=" + cardId + ", pan=***]";
    }
}

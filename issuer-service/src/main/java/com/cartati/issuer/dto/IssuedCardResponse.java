package com.cartati.issuer.dto;

/**
 * Réponse de l'émission, la SEULE qui contienne le PAN complet et le CVV (l'équivalent de la carte remise au
 * porteur). Envoyée avec {@code Cache-Control: no-store} ; le CVV n'est ensuite plus récupérable par personne.
 * {@code toString} masque les secrets si l'objet est journalisé par erreur.
 */
public record IssuedCardResponse(
        CardResponse card,
        String pan,
        String cvv
) {

    @Override
    public String toString() {
        return "IssuedCardResponse[card=" + card + ", pan=" + (card == null ? "***" : card.maskedPan())
                + ", cvv=***]";
    }
}

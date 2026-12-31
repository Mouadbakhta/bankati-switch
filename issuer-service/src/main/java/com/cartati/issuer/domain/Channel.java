package com.cartati.issuer.domain;

/** Canal du paiement (contrat : Channel). ECOMMERCE : boutique en ligne, OTP exigé · POS : terminal · WALLET : QR. */
public enum Channel {
    ECOMMERCE, POS, WALLET;

    /** POS : vérifié s'il est présent. WALLET : la carte est désignée par sa référence. */
    public boolean requiresCvv() {
        return this == ECOMMERCE;
    }
}

package com.cartati.issuer.domain;

/** Canal du paiement (contrat : Channel). ECOMMERCE : boutique en ligne, OTP exigé · POS : terminal · WALLET : QR. */
public enum Channel {
    ECOMMERCE, POS, WALLET;

    /** Le CVV est exigé partout sauf en WALLET (PAN issu du token-service, cryptogramme vérifié par le switch). */
    public boolean requiresCvv() {
        return this != WALLET;
    }
}

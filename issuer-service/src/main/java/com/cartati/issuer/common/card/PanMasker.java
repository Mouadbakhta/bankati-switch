package com.cartati.issuer.common.card;

/** Forme affichable d'un PAN : BIN et 4 derniers chiffres ({@code 453210******1234}). */
public final class PanMasker {

    private static final int VISIBLE_START = 6;
    private static final int VISIBLE_END = 4;
    private static final int MIN_PAN_LENGTH = 13;

    private PanMasker() {
    }

    public static String mask(String pan) {
        if (pan == null) {
            return null;
        }
        if (pan.length() < MIN_PAN_LENGTH) {
            // Trop court pour un PAN : garder 10 caractères visibles révélerait presque tout
            return "*".repeat(pan.length());
        }
        int end = pan.length() - VISIBLE_END;
        return pan.substring(0, VISIBLE_START) + "*".repeat(end - VISIBLE_START) + pan.substring(end);
    }
}

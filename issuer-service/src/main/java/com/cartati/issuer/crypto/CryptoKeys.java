package com.cartati.issuer.crypto;

import java.util.Base64;

/** Lecture des clés (base64) avec un message clair au démarrage si elles manquent : jamais de clé par défaut. */
final class CryptoKeys {

    static final int KEY_BYTES = 32;

    private CryptoKeys() {
    }

    static byte[] decode(String base64, String variable) {
        if (base64 == null || base64.isBlank()) {
            throw new IllegalStateException(variable + " manquante : générer avec « openssl rand -base64 32 »");
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(variable + " n'est pas du base64 valide");
        }
        if (key.length < KEY_BYTES) {
            throw new IllegalStateException(variable + " doit faire " + KEY_BYTES + " octets (256 bits)");
        }
        return key;
    }
}

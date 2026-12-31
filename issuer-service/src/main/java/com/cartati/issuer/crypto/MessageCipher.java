package com.cartati.issuer.crypto;

import org.springframework.stereotype.Component;

import com.cartati.issuer.config.IssuerProperties;

/** Chiffrement au repos du texte des SMS simulés, qui contient l'OTP (voir {@link AesGcm}). */
@Component
public class MessageCipher {

    private final AesGcm cipher;

    public MessageCipher(IssuerProperties properties) {
        this.cipher = new AesGcm(properties, "cartati-issuer-notification", "message");
    }

    public byte[] encrypt(String message) {
        return cipher.encrypt(message);
    }

    public String decrypt(byte[] stored) {
        return cipher.decrypt(stored);
    }
}

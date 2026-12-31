package com.cartati.issuer.crypto;

import org.springframework.stereotype.Component;

import com.cartati.issuer.config.IssuerProperties;

/** Chiffrement du PAN au repos (voir {@link AesGcm}). */
@Component
public class PanCipher {

    private final AesGcm cipher;

    public PanCipher(IssuerProperties properties) {
        this.cipher = new AesGcm(properties, "cartati-issuer-pan", "PAN");
    }

    public byte[] encrypt(String pan) {
        return cipher.encrypt(pan);
    }

    public String decrypt(byte[] stored) {
        return cipher.decrypt(stored);
    }
}

package com.cartati.issuer.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.cartati.issuer.config.IssuerProperties;

/**
 * AES-256-GCM avec {@code PAN_ENCRYPTION_KEY} (chiffrement authentifié : toute modification du chiffré est détectée
 * au déchiffrement). Un IV aléatoire de 12 octets par chiffrement. Format stocké :
 * {@code [version 1 octet][IV 12 octets][chiffré + tag 16 octets]} ; la version permettra une rotation de clé.
 */
final class AesGcm {

    private static final byte VERSION = 1;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private final SecretKey key;
    private final byte[] associatedData;
    private final String label;
    private final SecureRandom random = new SecureRandom();

    /**
     * @param associatedData propre à chaque usage : le chiffré de l'un ne peut pas être présenté comme celui d'un autre
     * @param label          ce qui est chiffré, pour les messages d'erreur
     */
    AesGcm(IssuerProperties properties, String associatedData, String label) {
        byte[] raw = CryptoKeys.decode(properties.crypto().panEncryptionKey(), "PAN_ENCRYPTION_KEY");
        this.key = new SecretKeySpec(Arrays.copyOf(raw, CryptoKeys.KEY_BYTES), "AES");
        this.associatedData = associatedData.getBytes(StandardCharsets.US_ASCII);
        this.label = label;
    }

    byte[] encrypt(String clear) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(associatedData);
            byte[] encrypted = cipher.doFinal(clear.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(1 + IV_BYTES + encrypted.length).put(VERSION).put(iv).put(encrypted).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Chiffrement impossible : " + label, e);
        }
    }

    String decrypt(byte[] stored) {
        if (stored == null || stored.length <= 1 + IV_BYTES || stored[0] != VERSION) {
            throw new IllegalStateException("Chiffré illisible : " + label);
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, stored, 1, IV_BYTES));
            cipher.updateAAD(associatedData);
            byte[] clear = cipher.doFinal(stored, 1 + IV_BYTES, stored.length - 1 - IV_BYTES);
            return new String(clear, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            // Mauvaise clé ou chiffré altéré : le tag GCM ne correspond pas. Pas de détail sur la donnée.
            throw new IllegalStateException("Chiffré invalide ou altéré : " + label);
        }
    }
}

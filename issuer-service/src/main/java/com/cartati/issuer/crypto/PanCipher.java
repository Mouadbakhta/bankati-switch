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

import org.springframework.stereotype.Component;

import com.cartati.issuer.config.IssuerProperties;

/**
 * Chiffrement du PAN au repos : AES-256-GCM (chiffrement authentifié : toute modification du chiffré est
 * détectée au déchiffrement). Un IV aléatoire de 12 octets par chiffrement : deux cartes au même PAN (impossible
 * ici) ou deux chiffrements du même PAN donnent des résultats différents.
 * Format stocké : {@code [version 1 octet][IV 12 octets][chiffré + tag 16 octets]} ; la version permettra une
 * rotation de clé.
 */
@Component
public class PanCipher {

    private static final byte VERSION = 1;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    /** Données associées : un chiffré de PAN ne peut pas être réutilisé comme chiffré d'autre chose. */
    private static final byte[] AAD = "cartati-issuer-pan".getBytes(StandardCharsets.US_ASCII);

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    public PanCipher(IssuerProperties properties) {
        byte[] raw = CryptoKeys.decode(properties.crypto().panEncryptionKey(), "PAN_ENCRYPTION_KEY");
        this.key = new SecretKeySpec(Arrays.copyOf(raw, CryptoKeys.KEY_BYTES), "AES");
    }

    public byte[] encrypt(String pan) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(AAD);
            byte[] encrypted = cipher.doFinal(pan.getBytes(StandardCharsets.US_ASCII));
            return ByteBuffer.allocate(1 + IV_BYTES + encrypted.length).put(VERSION).put(iv).put(encrypted).array();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Chiffrement du PAN impossible", e);
        }
    }

    public String decrypt(byte[] stored) {
        if (stored == null || stored.length <= 1 + IV_BYTES || stored[0] != VERSION) {
            throw new IllegalStateException("Chiffré de PAN illisible");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, stored, 1, IV_BYTES));
            cipher.updateAAD(AAD);
            byte[] pan = cipher.doFinal(stored, 1 + IV_BYTES, stored.length - 1 - IV_BYTES);
            return new String(pan, StandardCharsets.US_ASCII);
        } catch (GeneralSecurityException e) {
            // Mauvaise clé ou chiffré altéré : le tag GCM ne correspond pas. Pas de détail (rien sur le PAN).
            throw new IllegalStateException("Chiffré de PAN invalide ou altéré");
        }
    }
}

package com.cartati.issuer.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.cartati.issuer.config.IssuerProperties;

/**
 * Empreintes HMAC-SHA256 à clé secrète ({@code PAN_HMAC_KEY}).
 * <ul>
 *   <li>PAN : déterministe, donc indexable : l'autorisation retrouve la carte par {@code pan_hash} sans
 *       déchiffrer toute la table. Un simple SHA-256 ne suffirait pas : il n'y a que ~10^9 PAN possibles pour un
 *       BIN connu, une table volée serait inversée en quelques minutes ; sans la clé, c'est impossible.</li>
 *   <li>CVV : jamais stocké (règle PCI DSS) ; son HMAC est lié au PAN, donc deux cartes au même CVV ont des
 *       empreintes différentes, et il n'y a que 1 000 CVV possibles : la clé est indispensable.</li>
 * </ul>
 * Préfixes {@code PAN|}, {@code CVV|} et {@code OTP|} : une même clé, trois usages qui ne peuvent pas se confondre.
 */
@Component
public class CardDigests {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public CardDigests(IssuerProperties properties) {
        this.key = new SecretKeySpec(CryptoKeys.decode(properties.crypto().panHmacKey(), "PAN_HMAC_KEY"), ALGORITHM);
    }

    /** 64 caractères hexadécimaux. */
    public String panHash(String pan) {
        return hmac("PAN|" + pan);
    }

    public String cvvHash(String pan, String cvv) {
        return hmac("CVV|" + pan + "|" + cvv);
    }

    /**
     * Empreinte d'un OTP, liée à sa transaction : le même code pour deux paiements donne deux empreintes, et
     * sans la clé les 10^6 codes possibles ne peuvent pas être essayés hors ligne.
     */
    public String otpHash(UUID transactionId, String otp) {
        return hmac("OTP|" + transactionId + "|" + otp);
    }

    /** Comparaison à temps constant (pas d'information par la durée de la comparaison). */
    public boolean cvvMatches(String pan, String cvv, String expectedHash) {
        return MessageDigest.isEqual(cvvHash(pan, cvv).getBytes(StandardCharsets.US_ASCII),
                expectedHash.getBytes(StandardCharsets.US_ASCII));
    }

    private String hmac(String value) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC indisponible", e);
        }
    }
}

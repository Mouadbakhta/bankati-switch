package com.cartati.issuer.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class PanCipherTest {

    private static final String PAN = "4532101234567897";

    private final PanCipher cipher = new PanCipher(CryptoTestSupport.properties());

    @Test
    void encrypted_pan_round_trips_and_does_not_contain_the_pan() {
        byte[] stored = cipher.encrypt(PAN);

        assertThat(cipher.decrypt(stored)).isEqualTo(PAN);
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(PAN);
        // version (1) + IV (12) + 16 chiffres + tag GCM (16)
        assertThat(stored).hasSize(1 + 12 + 16 + 16);
    }

    @Test
    void the_same_pan_encrypts_differently_each_time_random_iv() {
        assertThat(cipher.encrypt(PAN)).isNotEqualTo(cipher.encrypt(PAN));
    }

    @Test
    void a_tampered_ciphertext_is_rejected_gcm_tag() {
        byte[] stored = cipher.encrypt(PAN);
        stored[stored.length - 1] ^= 1;

        assertThatThrownBy(() -> cipher.decrypt(stored))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining(PAN);
    }

    @Test
    void another_key_cannot_decrypt() {
        String otherKey = Base64.getEncoder().encodeToString("another-key-another-key-32bytes!".getBytes());
        PanCipher other = new PanCipher(CryptoTestSupport.properties(otherKey, CryptoTestSupport.HMAC_KEY));

        assertThatThrownBy(() -> other.decrypt(cipher.encrypt(PAN))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void missing_or_short_key_fails_at_startup() {
        assertThatThrownBy(() -> new PanCipher(CryptoTestSupport.properties("", CryptoTestSupport.HMAC_KEY)))
                .hasMessageContaining("PAN_ENCRYPTION_KEY");
        String shortKey = Base64.getEncoder().encodeToString("trop-courte".getBytes());
        assertThatThrownBy(() -> new PanCipher(CryptoTestSupport.properties(shortKey, CryptoTestSupport.HMAC_KEY)))
                .hasMessageContaining("32 octets");
    }
}

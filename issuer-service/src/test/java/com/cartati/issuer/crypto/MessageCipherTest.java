package com.cartati.issuer.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class MessageCipherTest {

    private static final String MESSAGE = "Votre code est 424242. Ne le communiquez à personne.";

    private final MessageCipher cipher = new MessageCipher(CryptoTestSupport.properties());

    @Test
    void an_accented_message_round_trips_and_is_not_readable() {
        byte[] stored = cipher.encrypt(MESSAGE);

        assertThat(cipher.decrypt(stored)).isEqualTo(MESSAGE);
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("424242");
    }

    @Test
    void a_message_and_a_pan_encrypted_with_the_same_key_are_not_interchangeable() {
        PanCipher panCipher = new PanCipher(CryptoTestSupport.properties());

        assertThatThrownBy(() -> panCipher.decrypt(cipher.encrypt(MESSAGE))).isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("424242");
        assertThatThrownBy(() -> cipher.decrypt(panCipher.encrypt("4532101234561236")))
                .isInstanceOf(IllegalStateException.class);
    }
}

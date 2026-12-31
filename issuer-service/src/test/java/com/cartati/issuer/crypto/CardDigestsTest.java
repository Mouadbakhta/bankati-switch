package com.cartati.issuer.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;

import org.junit.jupiter.api.Test;

class CardDigestsTest {

    private static final String PAN = "4532101234567897";

    private final CardDigests digests = new CardDigests(CryptoTestSupport.properties());

    @Test
    void pan_hash_is_deterministic_hex_and_does_not_reveal_the_pan() {
        String hash = digests.panHash(PAN);

        assertThat(hash).hasSize(64).matches("[0-9a-f]{64}").isEqualTo(digests.panHash(PAN)).doesNotContain(PAN);
        assertThat(digests.panHash("4532109876543217")).isNotEqualTo(hash);
    }

    @Test
    void pan_hash_depends_on_the_secret_key() {
        String otherKey = Base64.getEncoder().encodeToString("another-key-another-key-32bytes!".getBytes());
        CardDigests other = new CardDigests(CryptoTestSupport.properties(CryptoTestSupport.AES_KEY, otherKey));

        assertThat(other.panHash(PAN)).isNotEqualTo(digests.panHash(PAN));
    }

    @Test
    void cvv_hash_is_bound_to_the_pan_and_verified() {
        String hash = digests.cvvHash(PAN, "123");

        assertThat(digests.cvvMatches(PAN, "123", hash)).isTrue();
        assertThat(digests.cvvMatches(PAN, "124", hash)).isFalse();
        assertThat(digests.cvvHash("4532109876543217", "123")).isNotEqualTo(hash);
        assertThat(hash).isNotEqualTo(digests.panHash(PAN));
    }

    /** La même demande donne la même empreinte ; tout champ différent, déplacé ou absent en donne une autre. */
    @Test
    void request_hash_identifies_the_request_without_revealing_it() {
        String hash = digests.requestHash("tx", 1_000L, PAN, "123", null);

        assertThat(hash).matches("[0-9a-f]{64}").isEqualTo(digests.requestHash("tx", 1_000L, PAN, "123", null));
        assertThat(digests.requestHash("tx", 1_001L, PAN, "123", null)).isNotEqualTo(hash);
        assertThat(digests.requestHash("tx", 1_000L, PAN, null, "123")).isNotEqualTo(hash);
        assertThat(digests.requestHash("ab", "c")).isNotEqualTo(digests.requestHash("a", "bc"));
        assertThat(digests.requestHash("é")).isNotEqualTo(digests.requestHash("è"));
    }
}

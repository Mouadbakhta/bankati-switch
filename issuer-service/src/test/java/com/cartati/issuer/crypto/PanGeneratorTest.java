package com.cartati.issuer.crypto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.cartati.issuer.common.card.Luhn;

class PanGeneratorTest {

    private final PanGenerator generator = new PanGenerator();

    @Test
    void generated_pans_have_the_bank_bin_16_digits_and_pass_luhn() {
        for (int i = 0; i < 1000; i++) {
            String pan = generator.newPan("453210");
            assertThat(pan).hasSize(16).startsWith("453210").containsOnlyDigits();
            assertThat(Luhn.isValid(pan)).as(pan).isTrue();
        }
    }

    @Test
    void generated_pans_are_not_predictable() {
        Set<String> pans = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            pans.add(generator.newPan("453210"));
        }
        assertThat(pans).hasSizeGreaterThan(995);
    }

    @Test
    void cvv_has_three_digits_including_leading_zeros() {
        for (int i = 0; i < 1000; i++) {
            assertThat(generator.newCvv()).hasSize(3).containsOnlyDigits();
        }
    }
}

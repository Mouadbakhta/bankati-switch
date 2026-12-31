package com.cartati.issuer.common.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Numéros de démonstration publics (exemple de la norme, cartes de test des réseaux), jamais de vraies cartes. */
class LuhnTest {

    @ParameterizedTest
    @CsvSource({"7992739871,3", "411111111111111,1", "555555555555444,4", "37828224631000,5", "0,0"})
    void check_digit_matches_known_numbers(String partial, int expected) {
        assertThat(Luhn.checkDigit(partial)).isEqualTo(expected);
        assertThat(Luhn.isValid(partial + expected)).isTrue();
    }

    @Test
    void any_single_wrong_digit_is_detected() {
        String valid = "4111111111111111";
        for (int i = 0; i < valid.length(); i++) {
            char wrong = valid.charAt(i) == '9' ? '0' : (char) (valid.charAt(i) + 1);
            assertThat(Luhn.isValid(valid.substring(0, i) + wrong + valid.substring(i + 1))).as("position %d", i)
                    .isFalse();
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"0", "4111 1111 1111 1111", "411111111111111x", "٤١١١"})
    void anything_but_digits_is_invalid(String value) {
        assertThat(Luhn.isValid(value)).isFalse();
    }

    @Test
    void the_error_never_shows_the_number() {
        assertThatThrownBy(() -> Luhn.checkDigit("41111111111111x"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining("4111");
    }
}

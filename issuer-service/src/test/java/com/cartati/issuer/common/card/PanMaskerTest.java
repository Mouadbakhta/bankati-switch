package com.cartati.issuer.common.card;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PanMaskerTest {

    @ParameterizedTest
    @CsvSource({"4532100000001234,453210******1234", "4000000000006,400000***0006",
            "4000000000000000006,400000*********0006"})
    void only_the_bin_and_the_last_four_digits_stay_visible(String pan, String masked) {
        assertThat(PanMasker.mask(pan)).isEqualTo(masked);
    }

    @ParameterizedTest
    @CsvSource({"1234567890,**********", "123,***", "'',''"})
    void a_value_too_short_for_a_pan_is_fully_hidden(String value, String masked) {
        assertThat(PanMasker.mask(value)).isEqualTo(masked);
    }

    @Test
    void null_stays_null() {
        assertThat(PanMasker.mask(null)).isNull();
    }
}

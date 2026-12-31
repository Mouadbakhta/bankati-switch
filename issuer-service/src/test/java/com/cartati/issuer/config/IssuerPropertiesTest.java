package com.cartati.issuer.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

import com.cartati.issuer.domain.CardType;

class IssuerPropertiesTest {

    @Test
    void each_product_has_its_bin() {
        IssuerProperties.Bins bins = new IssuerProperties.Bins("453210", "453211", "453212");

        assertThat(bins.of(CardType.CLASSIC)).isEqualTo("453210");
        assertThat(bins.of(CardType.PREPAID)).isEqualTo("453211");
        assertThat(bins.of(CardType.VIRTUAL)).isEqualTo("453212");
    }

    @Test
    void a_bin_has_exactly_six_digits() {
        assertThatIllegalArgumentException().isThrownBy(() -> new IssuerProperties.Bins("453210", "45321", "453212"));
        assertThatIllegalArgumentException().isThrownBy(() -> new IssuerProperties.Bins("453210", "453211", null));
    }
}

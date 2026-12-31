package com.cartati.issuer.common.money;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MoneyTest {

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 99, 100, 12_550, -250, Long.MAX_VALUE, Long.MIN_VALUE})
    void cents_are_kept_exactly(long cents) {
        assertThat(Money.ofCents(cents).toCents()).isEqualTo(cents);
    }

    @ParameterizedTest
    @CsvSource({"0,0.00", "5,0.05", "12550,125.50", "2000000,20000.00", "-250,-2.50"})
    void text_form_is_decimal_with_two_digits(long cents, String text) {
        assertThat(Money.ofCents(cents)).hasToString(text);
    }

    @Test
    void additions_and_subtractions_are_exact() {
        // 0,10 + 0,20 : faux en virgule flottante
        assertThat(Money.ofCents(10).plus(Money.ofCents(20))).isEqualTo(Money.ofCents(30));
        assertThat(Money.ofCents(1_250).minus(Money.ofCents(1_000))).isEqualTo(Money.ofCents(250));
        assertThat(Money.ofCents(100).minus(Money.ofCents(100))).isEqualTo(Money.ZERO);
    }

    @Test
    void a_sum_too_large_for_the_database_is_refused_instead_of_overflowing() {
        Money sum = Money.ofCents(Long.MAX_VALUE).plus(Money.ofCents(1));
        assertThatThrownBy(sum::toCents).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void comparisons_are_strict() {
        assertThat(Money.ofCents(1).isPositive()).isTrue();
        assertThat(Money.ZERO.isPositive()).isFalse();
        assertThat(Money.ofCents(-1).isPositive()).isFalse();
        assertThat(Money.ofCents(101).isGreaterThan(Money.ofCents(100))).isTrue();
        assertThat(Money.ofCents(100).isGreaterThan(Money.ofCents(100))).isFalse();
    }

    @Test
    void equal_amounts_have_the_same_hash() {
        assertThat(Money.ofCents(500)).isEqualTo(Money.ofCents(500)).hasSameHashCodeAs(Money.ofCents(500));
        assertThat(Money.ofCents(500)).isNotEqualTo(Money.ofCents(501));
    }
}

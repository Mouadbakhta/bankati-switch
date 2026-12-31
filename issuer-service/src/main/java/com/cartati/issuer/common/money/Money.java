package com.cartati.issuer.common.money;

import java.math.BigDecimal;
import java.util.Objects;

/** Montant en MAD : {@link BigDecimal} à 2 décimales à l'intérieur, centimes entiers à l'extérieur (JSON, base). */
public final class Money {

    private static final int SCALE = 2;

    public static final Money ZERO = ofCents(0);

    private final BigDecimal amount;

    private Money(BigDecimal amount) {
        this.amount = amount;
    }

    public static Money ofCents(long cents) {
        return new Money(BigDecimal.valueOf(cents, SCALE));
    }

    /** @throws ArithmeticException si le montant dépasse la capacité d'un {@code long} */
    public long toCents() {
        return amount.movePointRight(SCALE).longValueExact();
    }

    public Money plus(Money other) {
        return new Money(amount.add(other.amount));
    }

    public Money minus(Money other) {
        return new Money(amount.subtract(other.amount));
    }

    public boolean isPositive() {
        return amount.signum() > 0;
    }

    public boolean isGreaterThan(Money other) {
        return amount.compareTo(other.amount) > 0;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Money other && amount.equals(other.amount);
    }

    @Override
    public int hashCode() {
        return Objects.hash(amount);
    }

    /** Montant décimal sans devise : {@code 125.50}. */
    @Override
    public String toString() {
        return amount.toPlainString();
    }
}

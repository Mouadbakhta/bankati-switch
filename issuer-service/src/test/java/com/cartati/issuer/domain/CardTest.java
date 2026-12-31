package com.cartati.issuer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.exception.CardClosedException;
import com.cartati.issuer.exception.DefinitiveOppositionException;
import com.cartati.issuer.exception.InvalidLimitsException;
import com.cartati.issuer.exception.UnsupportedCardOperationException;

class CardTest {

    private static final Money MAX_DAILY = Money.ofCents(2_000_000);
    private static final Money MAX_MONTHLY = Money.ofCents(5_000_000);

    private static Card card() {
        return Card.issueClassic(UUID.randomUUID(), UUID.randomUUID(),
                new Card.ProtectedPan(new byte[] {1, 2, 3}, "h".repeat(64), "453210******7897", "c".repeat(64)),
                YearMonth.of(2029, 12), Money.ofCents(500_000), Money.ofCents(2_000_000));
    }

    @Test
    void a_new_card_is_active_with_its_limits() {
        Card card = card();
        assertThat(card.getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card.getType()).isEqualTo(CardType.CLASSIC);
        assertThat(card.getDailyLimit()).isEqualTo(Money.ofCents(500_000));
        assertThat(card.getCardRef()).matches("cr_[0-9a-f]{32}").isNotEqualTo(card().getCardRef());
        assertThat(card.toString()).doesNotContain("hhhh").contains("453210******7897");
    }

    @Test
    void a_temporary_block_can_be_lifted() {
        Card card = card();
        card.block(BlockReason.TEMPORARY, Instant.now());
        assertThat(card.isBlocked()).isTrue();

        card.unblock();
        assertThat(card.getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(card.getBlockReason()).isNull();
    }

    @Test
    void a_stolen_card_can_never_be_unblocked() {
        Card card = card();
        card.block(BlockReason.STOLEN, Instant.now());

        assertThatThrownBy(card::unblock).isInstanceOf(DefinitiveOppositionException.class);
        assertThat(card.isBlocked()).isTrue();
    }

    @Test
    void opposition_replaces_a_temporary_block_but_never_the_reverse() {
        Card card = card();
        card.block(BlockReason.TEMPORARY, Instant.now());
        card.block(BlockReason.LOST, Instant.now());
        assertThat(card.getBlockReason()).isEqualTo(BlockReason.LOST);

        card.block(BlockReason.TEMPORARY, Instant.now());
        assertThat(card.getBlockReason()).isEqualTo(BlockReason.LOST);
    }

    @Test
    void limits_must_be_positive_daily_not_above_monthly_and_within_bank_maximums() {
        Card card = card();
        assertThatThrownBy(() -> card.changeLimits(Money.ofCents(300_000), Money.ofCents(200_000), MAX_DAILY,
                MAX_MONTHLY)).isInstanceOf(InvalidLimitsException.class);
        assertThatThrownBy(() -> card.changeLimits(Money.ZERO, Money.ofCents(200_000), MAX_DAILY, MAX_MONTHLY))
                .isInstanceOf(InvalidLimitsException.class);
        assertThatThrownBy(() -> card.changeLimits(Money.ofCents(2_000_001), Money.ofCents(5_000_000), MAX_DAILY,
                MAX_MONTHLY)).isInstanceOf(InvalidLimitsException.class);

        card.changeLimits(Money.ofCents(100_000), Money.ofCents(300_000), MAX_DAILY, MAX_MONTHLY);
        assertThat(card.getDailyLimit()).isEqualTo(Money.ofCents(100_000));
        assertThat(card.getMonthlyLimit()).isEqualTo(Money.ofCents(300_000));
    }

    @Test
    void a_card_is_valid_until_the_end_of_its_expiry_month() {
        Card card = card();
        assertThat(card.isExpiredAt(YearMonth.of(2029, 12))).isFalse();
        assertThat(card.isExpiredAt(YearMonth.of(2030, 1))).isTrue();
    }

    private static Card prepaid() {
        return Card.issuePrepaid(UUID.randomUUID(), UUID.randomUUID(),
                new Card.ProtectedPan(new byte[] {1, 2, 3}, "p".repeat(64), "453210******1234", "c".repeat(64)),
                YearMonth.of(2029, 12), Money.ofCents(500_000), Money.ofCents(2_000_000));
    }

    @Test
    void a_prepaid_card_is_closed_for_good_even_when_stolen() {
        Card card = prepaid();
        card.block(BlockReason.STOLEN, Instant.now());

        card.close(Instant.parse("2026-12-12T10:00:00.123456789Z"));

        assertThat(card.getType()).isEqualTo(CardType.PREPAID);
        assertThat(card.isClosed()).isTrue();
        assertThat(card.getClosedAt()).isEqualTo(Instant.parse("2026-12-12T10:00:00.123456Z"));
        assertThatThrownBy(() -> card.close(Instant.now())).isInstanceOf(CardClosedException.class);
        assertThatThrownBy(card::unblock).isInstanceOf(CardClosedException.class);
        assertThatThrownBy(() -> card.block(BlockReason.TEMPORARY, Instant.now()))
                .isInstanceOf(CardClosedException.class);
        assertThatThrownBy(() -> card.changeLimits(Money.ofCents(100), Money.ofCents(200), MAX_DAILY, MAX_MONTHLY))
                .isInstanceOf(CardClosedException.class);
    }

    @Test
    void a_classic_card_is_not_closed() {
        Card card = card();
        assertThatThrownBy(() -> card.close(Instant.now())).isInstanceOf(UnsupportedCardOperationException.class);
        assertThat(card.getStatus()).isEqualTo(CardStatus.ACTIVE);
    }

    private static Card virtual(VirtualUsage usage, Instant validUntil, String merchantId) {
        return Card.issueVirtual(UUID.randomUUID(), UUID.randomUUID(),
                new Card.ProtectedPan(new byte[] {1, 2, 3}, "v".repeat(64), "453210******5678", "c".repeat(64)),
                usage, validUntil, Money.ofCents(20_000), merchantId);
    }

    @Test
    void a_virtual_card_expires_at_its_exact_end_of_validity() {
        Instant until = Instant.parse("2026-12-31T23:30:00Z");
        Card card = virtual(VirtualUsage.DURATION, until, null);

        assertThat(card.getType()).isEqualTo(CardType.VIRTUAL);
        assertThat(card.getExpiry()).isEqualTo(YearMonth.of(2026, 12));
        assertThat(card.getMaxAmount()).isEqualTo(Money.ofCents(20_000));
        assertThat(card.isExpiredAt(until.minusSeconds(1))).isFalse();
        assertThat(card.isExpiredAt(until)).isTrue();
        // Une classique, elle, vaut jusqu'à la fin de son mois d'expiration
        assertThat(card().isExpiredAt(Instant.parse("2029-12-31T23:59:59Z"))).isFalse();
        assertThat(card().isExpiredAt(Instant.parse("2030-01-01T00:00:00Z"))).isTrue();
    }

    @Test
    void a_virtual_card_may_be_restricted_to_one_merchant() {
        Card locked = virtual(VirtualUsage.SINGLE_USE, Instant.now().plusSeconds(3600), "M-0001");
        Card open = virtual(VirtualUsage.DURATION, Instant.now().plusSeconds(3600), " ");

        assertThat(locked.isSingleUse()).isTrue();
        assertThat(locked.refusesMerchant("M-0001")).isFalse();
        assertThat(locked.refusesMerchant("M-0002")).isTrue();
        assertThat(open.getAllowedMerchantId()).isNull();
        assertThat(open.refusesMerchant("M-0002")).isFalse();
    }

    @Test
    void a_virtual_card_needs_a_positive_maximum() {
        assertThatThrownBy(() -> Card.issueVirtual(UUID.randomUUID(), UUID.randomUUID(),
                new Card.ProtectedPan(new byte[] {1}, "v".repeat(64), "453210******5678", "c".repeat(64)),
                VirtualUsage.DURATION, Instant.now(), Money.ofCents(0), null))
                .isInstanceOf(InvalidLimitsException.class);
    }
}

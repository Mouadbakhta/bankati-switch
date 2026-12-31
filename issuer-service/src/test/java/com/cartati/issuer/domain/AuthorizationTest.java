package com.cartati.issuer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.IllegalTransitionException;
import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.exception.InvalidAmountException;
import com.cartati.issuer.exception.RefundExceedsCapturedException;

class AuthorizationTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:15:30Z");

    @Test
    void a_tombstoned_authorization_is_refused_without_card() {
        Authorization authorization = Authorization.tombstoned(request(), NOW);
        assertThat(authorization.getStatus()).isEqualTo(TransactionStatus.REFUSEE);
        assertThat(authorization.getRefusalCode()).isEqualTo(RefusalCode.BANQUE_INDISPONIBLE);
        assertThat(authorization.getDeclineDetail()).isEqualTo(DeclineDetail.REVERSAL_ALREADY_RECEIVED);
        assertThat(authorization.getCardId()).isNull();
    }

    @Test
    void awaiting_an_otp_keeps_the_authorization_pending_until_the_decision() {
        Authorization authorization = pending();
        authorization.awaitOtp(NOW);
        assertThat(authorization.isAwaitingOtp()).isTrue();

        authorization.authorize("A1B2C3", NOW.plusSeconds(30));
        assertThat(authorization.getStatus()).isEqualTo(TransactionStatus.AUTORISEE);
        assertThat(authorization.getPendingReason()).isNull();
        assertThat(authorization.getRespondedAt()).isEqualTo(NOW.plusSeconds(30));
    }

    @Test
    void a_decided_authorization_cannot_be_decided_again() {
        Authorization authorization = pending();
        authorization.refuse(Refusal.of(RefusalCode.SOLDE_INSUFFISANT), NOW);

        assertThatThrownBy(() -> authorization.authorize("A1B2C3", NOW))
                .isInstanceOf(IllegalTransitionException.class);
        assertThatThrownBy(() -> authorization.awaitOtp(NOW)).isInstanceOf(IllegalStateException.class);
        assertThat(authorization.getRefusalCode()).isEqualTo(RefusalCode.SOLDE_INSUFFISANT);
    }

    @Test
    void a_capture_takes_the_whole_authorized_amount_and_keeps_its_operation_id() {
        Authorization authorization = pending();
        authorization.authorize("A1B2C3", NOW);
        UUID operationId = UUID.randomUUID();

        authorization.capture(operationId, Money.ofCents(1_250), NOW.plusSeconds(60));

        assertThat(authorization.getStatus()).isEqualTo(TransactionStatus.CAPTUREE);
        assertThat(authorization.getCapturedAmount()).isEqualTo(Money.ofCents(1_250));
        assertThat(authorization.getCapturedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(authorization.getCaptureOperationId()).isEqualTo(operationId);
        assertThat(authorization.getRespondedAt()).isEqualTo(NOW);
    }

    @Test
    void a_capture_of_another_amount_or_of_a_pending_authorization_is_refused() {
        Authorization authorized = pending();
        authorized.authorize("A1B2C3", NOW);
        for (long amount : new long[] {1_249, 1_251}) {
            assertThatThrownBy(() -> authorized.capture(UUID.randomUUID(), Money.ofCents(amount), NOW))
                    .isInstanceOf(InvalidAmountException.class);
        }
        assertThat(authorized.getStatus()).isEqualTo(TransactionStatus.AUTORISEE);
        assertThat(authorized.getCaptureOperationId()).isNull();

        Authorization pending = pending();
        assertThatThrownBy(() -> pending.capture(UUID.randomUUID(), Money.ofCents(1_250), NOW))
                .isInstanceOf(IllegalTransitionException.class);
        assertThat(pending.getCapturedAt()).isNull();
    }

    @Test
    void refunds_add_up_to_the_captured_amount_then_the_transaction_is_refunded() {
        Authorization authorization = pending();
        authorization.authorize("A1B2C3", NOW);
        authorization.capture(UUID.randomUUID(), Money.ofCents(1_250), NOW);

        authorization.refund(Money.ofCents(500));
        assertThat(authorization.getStatus()).isEqualTo(TransactionStatus.CAPTUREE);
        assertThatThrownBy(() -> authorization.refund(Money.ofCents(751)))
                .isInstanceOf(RefundExceedsCapturedException.class);
        authorization.refund(Money.ofCents(750));

        assertThat(authorization.getStatus()).isEqualTo(TransactionStatus.REMBOURSEE);
        assertThat(authorization.getRefundedAmount()).isEqualTo(Money.ofCents(1_250));
        assertThatThrownBy(() -> authorization.refund(Money.ofCents(1)))
                .isInstanceOf(RefundExceedsCapturedException.class);
    }

    @Test
    void an_authorization_not_captured_cannot_be_refunded() {
        Authorization authorization = pending();
        authorization.authorize("A1B2C3", NOW);
        assertThatThrownBy(() -> authorization.refund(Money.ofCents(100)))
                .isInstanceOf(IllegalTransitionException.class);
    }

    private static Authorization pending() {
        Card card = Card.issueClassic(UUID.randomUUID(), UUID.randomUUID(),
                new Card.ProtectedPan(new byte[] {1}, "pan-hash", "453210******1234", "cvv-hash"),
                YearMonth.of(2029, 12), Money.ofCents(500_000), Money.ofCents(2_000_000));
        Authorization authorization = Authorization.create(request(), card, NOW);
        assertThat(authorization.getStatus()).isEqualTo(TransactionStatus.EN_ATTENTE);
        assertThat(authorization.getAccountId()).isEqualTo(card.getAccountId());
        return authorization;
    }

    private static Authorization.Request request() {
        return new Authorization.Request(UUID.randomUUID(), Money.ofCents(1250), "MAD", Channel.POS, "M-1", "MA",
                "5411", "453210******1234", NOW);
    }
}

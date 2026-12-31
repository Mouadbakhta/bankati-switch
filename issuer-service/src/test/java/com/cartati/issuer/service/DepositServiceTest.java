package com.cartati.issuer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.domain.LedgerEntry;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.dto.DepositRequest;
import com.cartati.issuer.exception.IdempotencyConflictException;
import com.cartati.issuer.mapper.CardholderMapper;

@ExtendWith(MockitoExtension.class)
class DepositServiceTest {

    @Mock
    private LedgerWriter ledgerWriter;

    private final UUID accountId = UUID.randomUUID();
    private final UUID depositId = UUID.randomUUID();

    private DepositService service() {
        return new DepositService(ledgerWriter, new CardholderMapper());
    }

    @Test
    void first_deposit_is_written_and_not_replayed() {
        LedgerEntry entry = LedgerEntry.deposit(accountId, Money.ofCents(5000), depositId);
        when(ledgerWriter.find(depositId, LedgerEntryType.DEPOSIT)).thenReturn(Optional.empty());
        when(ledgerWriter.deposit(accountId, Money.ofCents(5000), depositId)).thenReturn(entry);

        DepositService.Result result = service().deposit(accountId, new DepositRequest(depositId, 5000L));

        assertThat(result.replayed()).isFalse();
        assertThat(result.response().amount()).isEqualTo(5000);
        assertThat(result.response().depositId()).isEqualTo(depositId);
    }

    @Test
    void same_request_twice_is_replayed_without_a_second_credit() {
        LedgerEntry entry = LedgerEntry.deposit(accountId, Money.ofCents(5000), depositId);
        when(ledgerWriter.find(depositId, LedgerEntryType.DEPOSIT)).thenReturn(Optional.of(entry));

        DepositService.Result result = service().deposit(accountId, new DepositRequest(depositId, 5000L));

        assertThat(result.replayed()).isTrue();
        assertThat(result.response().depositedAt()).isEqualTo(entry.getCreatedAt());
        verify(ledgerWriter, never()).deposit(any(), any(), any());
    }

    @Test
    void same_key_with_another_amount_is_a_conflict() {
        LedgerEntry entry = LedgerEntry.deposit(accountId, Money.ofCents(5000), depositId);
        when(ledgerWriter.find(depositId, LedgerEntryType.DEPOSIT)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service().deposit(accountId, new DepositRequest(depositId, 9999L)))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void same_key_on_another_account_is_a_conflict() {
        LedgerEntry entry = LedgerEntry.deposit(UUID.randomUUID(), Money.ofCents(5000), depositId);
        when(ledgerWriter.find(depositId, LedgerEntryType.DEPOSIT)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service().deposit(accountId, new DepositRequest(depositId, 5000L)))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void losing_a_concurrent_race_replays_the_winner() {
        LedgerEntry winner = LedgerEntry.deposit(accountId, Money.ofCents(5000), depositId);
        when(ledgerWriter.find(depositId, LedgerEntryType.DEPOSIT))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(winner));
        when(ledgerWriter.deposit(accountId, Money.ofCents(5000), depositId))
                .thenThrow(new DataIntegrityViolationException("uk_ledger_operation"));

        DepositService.Result result = service().deposit(accountId, new DepositRequest(depositId, 5000L));

        assertThat(result.replayed()).isTrue();
        assertThat(result.response().depositedAt()).isEqualTo(winner.getCreatedAt());
    }

    @Test
    void ledger_entry_refuses_a_non_positive_amount() {
        assertThatThrownBy(() -> LedgerEntry.deposit(accountId, Money.ZERO, depositId))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> LedgerEntry.deposit(accountId, Money.ofCents(-1), depositId))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

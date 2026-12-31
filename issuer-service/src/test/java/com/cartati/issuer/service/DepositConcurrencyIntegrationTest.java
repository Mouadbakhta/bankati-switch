package com.cartati.issuer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.domain.Account;
import com.cartati.issuer.domain.Cardholder;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.dto.DepositRequest;
import com.cartati.issuer.dto.DepositResponse;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.CardholderRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;

/**
 * Concurrence réelle sur PostgreSQL : tous les threads partent ensemble (CountDownLatch).
 * Prouve l'UPDATE atomique (aucun versement perdu) et l'idempotence sous course (un seul crédit).
 */
class DepositConcurrencyIntegrationTest extends PostgresIntegrationTest {

    private static final int THREADS = 16;

    @Autowired
    private DepositService depositService;
    @Autowired
    private CardholderRepository cardholderRepository;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private LedgerEntryRepository ledgerRepository;

    @Test
    void concurrent_distinct_deposits_are_all_credited() throws Exception {
        UUID accountId = newAccount();

        List<DepositResponse> responses = runConcurrently(
                () -> depositService.deposit(accountId, new DepositRequest(UUID.randomUUID(), 1000L)).response());

        assertThat(responses).hasSize(THREADS);
        assertThat(accountRepository.findById(accountId).orElseThrow().getAvailable())
                .isEqualTo(Money.ofCents(1000L * THREADS));
    }

    @Test
    void the_same_deposit_sent_concurrently_is_credited_once_with_one_response() throws Exception {
        UUID accountId = newAccount();
        UUID depositId = UUID.randomUUID();

        List<DepositResponse> responses = runConcurrently(
                () -> depositService.deposit(accountId, new DepositRequest(depositId, 2500L)).response());

        assertThat(responses).hasSize(THREADS).allMatch(r -> r.equals(responses.get(0)));
        assertThat(accountRepository.findById(accountId).orElseThrow().getAvailable()).isEqualTo(Money.ofCents(2500));
        assertThat(ledgerRepository.countByOperationIdAndType(depositId, LedgerEntryType.DEPOSIT)).isEqualTo(1);
    }

    private UUID newAccount() {
        Cardholder cardholder = cardholderRepository.save(
                Cardholder.create(UUID.randomUUID(), "Course", "Test", null, null));
        return accountRepository.save(Account.open(cardholder.getId())).getId();
    }

    private <T> List<T> runConcurrently(Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}

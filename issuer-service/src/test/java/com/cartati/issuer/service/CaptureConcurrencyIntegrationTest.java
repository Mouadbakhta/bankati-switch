package com.cartati.issuer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.domain.ReversalReason;
import com.cartati.issuer.exception.RequestInProgressException;
import com.cartati.issuer.idempotency.IdempotentResponse;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Captures simultanées et capture qui croise une annulation : la provision n'est consommée qu'une fois. */
class CaptureConcurrencyIntegrationTest extends PostgresIntegrationTest {

    private static final int THREADS = 8;

    @Autowired
    private CaptureService captureService;
    @Autowired
    private CancelService cancelService;
    @Autowired
    private ReversalService reversalService;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private LedgerEntryRepository ledgerRepository;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    @Test
    void the_same_capture_sent_eight_times_at_once_debits_once() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 10_000, "POS");
        UUID operationId = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<IdempotentResponse>> results = new ArrayList<>();
        try {
            for (int i = 0; i < THREADS; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return captureService.capture(transactionId, operationId, 10_000);
                }));
            }
            start.countDown();
            assertExactlyOneProcessed(results, () -> captureService.capture(transactionId, operationId, 10_000));
        } finally {
            pool.shutdownNow();
        }
        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(90_000));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(0));
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.CAPTURE)).isEqualTo(1);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.RELEASE)).isZero();
    }

    @Test
    void a_capture_racing_a_cancel_or_a_reversal_ends_either_captured_or_released_never_both() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                boolean byKafka = round % 2 == 0;
                UUID transactionId = UUID.randomUUID();
                fixtures.authorize(transactionId, card, 1_000, "POS");
                CountDownLatch start = new CountDownLatch(1);
                Future<?> capture = pool.submit(() -> {
                    start.await();
                    return captureService.capture(transactionId, UUID.randomUUID(), 1_000);
                });
                Future<?> cancel = pool.submit(() -> {
                    start.await();
                    return byKafka ? reversalService.reverse(transactionId, ReversalReason.ISSUER_TIMEOUT, 1_000L)
                            : cancelService.cancel(transactionId, UUID.randomUUID());
                });
                start.countDown();
                boolean captured = succeeded(capture);
                boolean cancelled = succeeded(cancel);
                assertThat(captured).isNotEqualTo(cancelled);
            }
        } finally {
            pool.shutdownNow();
        }
        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(0));
        long capturedCount = ledgerRepository.findAll().stream()
                .filter(e -> e.getAccountId().equals(card.accountId()) && e.getType() == LedgerEntryType.CAPTURE)
                .count();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(100_000 - capturedCount * 1_000));
    }

    private static boolean succeeded(Future<?> future) throws Exception {
        try {
            future.get(10, TimeUnit.SECONDS);
            return true;
        } catch (java.util.concurrent.ExecutionException e) {
            return false;
        }
    }

    /** Un seul traitement ; les autres appels ont reçu la même réponse, ou REQUEST_IN_PROGRESS. */
    static void assertExactlyOneProcessed(List<Future<IdempotentResponse>> results,
                                          Supplier<IdempotentResponse> sameRequest) throws Exception {
        List<IdempotentResponse> answers = new ArrayList<>();
        for (Future<IdempotentResponse> result : results) {
            try {
                answers.add(result.get(10, TimeUnit.SECONDS));
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(RequestInProgressException.class);
            }
        }
        assertThat(answers).filteredOn(answer -> !answer.replayed()).hasSize(1);
        IdempotentResponse replay = sameRequest.get();
        assertThat(replay.replayed()).isTrue();
        assertThat(answers).allMatch(answer -> answer.body().equals(replay.body()));
    }
}

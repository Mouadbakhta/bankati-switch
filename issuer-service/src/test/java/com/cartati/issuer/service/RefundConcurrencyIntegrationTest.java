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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.exception.RefundExceedsCapturedException;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Critère d'acceptation du lot L13 : des remboursements partiels envoyés EN MÊME TEMPS ne dépassent jamais le
 * montant capturé (verrou du transactionId + contrôle sur le total à jour).
 */
class RefundConcurrencyIntegrationTest extends PostgresIntegrationTest {

    private static final int THREADS = 10;

    @Autowired
    private RefundService refundService;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private AuthorizationRepository authorizationRepository;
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
    void ten_simultaneous_partial_refunds_never_exceed_the_captured_amount() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = fixtures.captured(card, 10_000);
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<RefundService.Result>> results = new ArrayList<>();
        try {
            for (int i = 0; i < THREADS; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return refundService.refund(UUID.randomUUID(), tx, 3_000);
                }));
            }
            start.countDown();
            int accepted = 0;
            int excessive = 0;
            for (Future<RefundService.Result> result : results) {
                try {
                    result.get(10, TimeUnit.SECONDS);
                    accepted++;
                } catch (ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(RefundExceedsCapturedException.class);
                    excessive++;
                }
            }
            assertThat(accepted).isEqualTo(3);
            assertThat(excessive).isEqualTo(7);
        } finally {
            pool.shutdownNow();
        }
        var authorization = authorizationRepository.findById(tx).orElseThrow();
        assertThat(authorization.getRefundedAmount()).isEqualTo(Money.ofCents(9_000));
        assertThat(authorization.getStatus()).isEqualTo(TransactionStatus.CAPTUREE);
        assertThat(accountRepository.findById(card.accountId()).orElseThrow().getAvailable())
                .isEqualTo(Money.ofCents(99_000));
    }

    @Test
    void the_same_refund_sent_ten_times_at_once_credits_once() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = fixtures.captured(card, 10_000);
        UUID refundId = UUID.randomUUID();
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<RefundService.Result>> results = new ArrayList<>();
        try {
            for (int i = 0; i < THREADS; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return refundService.refund(refundId, tx, 4_000);
                }));
            }
            start.countDown();
            long fresh = 0;
            for (Future<RefundService.Result> result : results) {
                if (!result.get(10, TimeUnit.SECONDS).replayed()) {
                    fresh++;
                }
            }
            assertThat(fresh).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(accountRepository.findById(card.accountId()).orElseThrow().getAvailable())
                .isEqualTo(Money.ofCents(94_000));
    }
}

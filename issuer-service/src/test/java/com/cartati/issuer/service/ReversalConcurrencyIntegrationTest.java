package com.cartati.issuer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.Channel;
import com.cartati.issuer.domain.ReversalReason;
import com.cartati.issuer.dto.CardData;
import com.cartati.issuer.dto.IssuerAuthorizationRequest;
import com.cartati.issuer.dto.MerchantData;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Le piège du timeout : la demande retardée et son reversal arrivent EN MÊME TEMPS chez l'émetteur. Quel que
 * soit l'ordre imposé par le verrou du transactionId, le compte finit intact et rien ne reste provisionné.
 */
class ReversalConcurrencyIntegrationTest extends PostgresIntegrationTest {

    private static final int ROUNDS = 10;

    @Autowired
    private AuthorizationService authorizationService;
    @Autowired
    private ReversalService reversalService;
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
    void an_authorization_racing_its_reversal_never_leaves_money_held() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                UUID transactionId = UUID.randomUUID();
                IssuerAuthorizationRequest request = new IssuerAuthorizationRequest(transactionId, Channel.POS,
                        3_000L, "MAD", new MerchantData("M-0001", "MA", "5411"),
                        new CardData(card.pan(), card.expiryMonth(), card.expiryYear(), card.cvv()), null, null,
                        Instant.now());
                CountDownLatch start = new CountDownLatch(1);
                Future<?> authorization = pool.submit(() -> {
                    start.await();
                    return authorizationService.authorize(request);
                });
                Future<?> reversal = pool.submit(() -> {
                    start.await();
                    return reversalService.reverse(transactionId, ReversalReason.ISSUER_TIMEOUT, 3_000L);
                });
                start.countDown();
                authorization.get(10, TimeUnit.SECONDS);
                reversal.get(10, TimeUnit.SECONDS);

                TransactionStatus status = authorizationRepository.findById(transactionId).orElseThrow().getStatus();
                assertThat(status).isIn(TransactionStatus.ANNULEE, TransactionStatus.REFUSEE);
            }
        } finally {
            pool.shutdownNow();
        }
        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(100_000));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(0));
    }
}

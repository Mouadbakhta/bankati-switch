package com.cartati.issuer.service;

import static com.cartati.issuer.support.TestJwt.agent;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.domain.Channel;
import com.cartati.issuer.dto.CardData;
import com.cartati.issuer.dto.IssuerAuthorizationRequest;
import com.cartati.issuer.dto.MerchantData;
import com.cartati.issuer.dto.TopupRequest;
import com.cartati.issuer.exception.KycCeilingExceededException;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Problème métier « une recharge et un paiement arrivent en même temps sur une prépayée » : tous les threads
 * partent ensemble (CountDownLatch) sur PostgreSQL réel. Recharge et provision sont deux UPDATE atomiques sur la
 * même ligne de compte, chacun avec son mouvement au ledger : le solde final est exactement celui que donne le
 * ledger, quel que soit l'ordre d'arrivée.
 */
class PrepaidConcurrencyIntegrationTest extends PostgresIntegrationTest {

    private static final int PAIRS = 8;

    @Autowired
    private PrepaidService prepaidService;
    @Autowired
    private AuthorizationService authorizationService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    /** Critère d'acceptation du lot L12. */
    @Test
    void concurrent_topups_and_payments_on_a_prepaid_keep_the_balance_exact() throws Exception {
        IssuedCard card = fixtures.prepaid(fixtures.holder(0), "FULL");
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 100_000, null, agent()).andExpect(status().isCreated());

        // 8 recharges de 100 MAD et 8 paiements de 150 MAD, mélangés et lancés ensemble
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < PAIRS; i++) {
            tasks.add(asAgent(() -> {
                prepaidService.topUp(card.cardId(), new TopupRequest(UUID.randomUUID(), 10_000L, null));
                return null;
            }));
            tasks.add(() -> fixtures.json(authorizationService.authorize(payment(card, 15_000)).body())
                    .get("status").asText().equals("AUTORISEE"));
        }
        List<Boolean> results = runConcurrently(tasks);

        long authorized = results.stream().filter(Boolean.TRUE::equals).count();
        // Au pire, tous les paiements passent avant les recharges : 1 000 MAD couvrent 6 paiements de 150 MAD
        assertThat(authorized).isBetween(6L, (long) PAIRS);
        long expectedAvailable = 100_000 + PAIRS * 10_000L - authorized * 15_000;
        assertAccount(card.accountId(), expectedAvailable, authorized * 15_000);
        // Le ledger explique le solde au centime près : recharges − provisions = disponible
        assertThat(sum(card.accountId(), "TOPUP") - sum(card.accountId(), "HOLD")).isEqualTo(expectedAvailable);
        assertThat(count(card.accountId(), "TOPUP")).isEqualTo(1 + PAIRS);
        assertThat(count(card.accountId(), "HOLD")).isEqualTo(authorized);
    }

    @Test
    void concurrent_topups_never_exceed_the_kyc_ceiling() throws Exception {
        IssuedCard card = fixtures.prepaid(fixtures.holder(0), "BASIC");

        // 16 recharges de 300 MAD pour un plafond BASIC de 2 000 MAD : exactement 6 passent
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            tasks.add(asAgent(() -> {
                try {
                    prepaidService.topUp(card.cardId(), new TopupRequest(UUID.randomUUID(), 30_000L, null));
                    return true;
                } catch (KycCeilingExceededException e) {
                    return false;
                }
            }));
        }
        List<Boolean> results = runConcurrently(tasks);

        assertThat(results).filteredOn(Boolean.TRUE::equals).hasSize(6);
        assertAccount(card.accountId(), 180_000, 0);
        assertThat(count(card.accountId(), "TOPUP")).isEqualTo(6);
    }

    @Test
    void the_same_topup_sent_concurrently_is_credited_once() throws Exception {
        IssuedCard card = fixtures.prepaid(fixtures.holder(0), null);
        UUID topupId = UUID.randomUUID();

        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            tasks.add(asAgent(() -> prepaidService.topUp(card.cardId(), new TopupRequest(topupId, 2_500L, null))
                    .replayed()));
        }
        List<Boolean> replayed = runConcurrently(tasks);

        assertThat(replayed).filteredOn(Boolean.FALSE::equals).hasSize(1);
        assertAccount(card.accountId(), 2_500, 0);
        assertThat(count(card.accountId(), "TOPUP")).isEqualTo(1);
    }

    private IssuerAuthorizationRequest payment(IssuedCard card, long amount) {
        return new IssuerAuthorizationRequest(UUID.randomUUID(), Channel.POS, amount, "MAD",
                new MerchantData("M-PREP", "MA", "5411"),
                new CardData(card.pan(), card.expiryMonth(), card.expiryYear(), card.cvv()), null, null, Instant.now());
    }

    /** La recharge lit l'appelant dans le contexte de sécurité, propre à chaque thread : un agent pour la tâche. */
    private static <T> Callable<T> asAgent(Callable<T> task) {
        return () -> {
            Jwt jwt = Jwt.withTokenValue("test").header("alg", "none").subject(UUID.randomUUID().toString()).build();
            SecurityContextHolder.getContext().setAuthentication(
                    new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_AGENT"))));
            try {
                return task.call();
            } finally {
                SecurityContextHolder.clearContext();
            }
        };
    }

    private <T> List<T> runConcurrently(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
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

    private long sum(UUID accountId, String type) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(amount), 0) FROM ledger_entries WHERE account_id = ? "
                + "AND entry_type = ?", Long.class, accountId, type);
    }

    private long count(UUID accountId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM ledger_entries WHERE account_id = ? AND entry_type = ?",
                Long.class, accountId, type);
    }

    private void assertAccount(UUID accountId, long available, long held) {
        var row = jdbc.queryForMap("SELECT available, held FROM accounts WHERE id = ?", accountId);
        assertThat(row.get("available")).isEqualTo(available);
        assertThat(row.get("held")).isEqualTo(held);
    }
}

package com.cartati.issuer.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.Channel;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.dto.CardData;
import com.cartati.issuer.dto.IssuerAuthorizationRequest;
import com.cartati.issuer.dto.IssuerAuthorizationResponse;
import com.cartati.issuer.dto.MerchantData;
import com.cartati.issuer.exception.RequestInProgressException;
import com.cartati.issuer.idempotency.IdempotentResponse;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Pièges de concurrence sur PostgreSQL réel : tous les threads partent ensemble (CountDownLatch).
 * Les débits concurrents passent par des cartes DIFFÉRENTES d'un même compte : le verrou de carte ne les
 * sérialise pas, seul l'UPDATE conditionnel atomique du compte protège le solde.
 */
class AuthorizationConcurrencyIntegrationTest extends PostgresIntegrationTest {

    private static final int THREADS = 16;

    @Autowired
    private AuthorizationService authorizationService;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private LedgerEntryRepository ledgerRepository;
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

    @Test
    void two_concurrent_debits_with_balance_for_only_one_give_exactly_one_success() throws Exception {
        IssuedCard first = fixtures.cardWithBalance(10_000);
        IssuedCard second = fixtures.issueCard(first.accountId(), first.userId(), null, null);
        List<IssuedCard> cards = List.of(first, second);

        List<IssuerAuthorizationResponse> responses = runConcurrently(2,
                i -> decide(request(UUID.randomUUID(), cards.get(i), 8_000)));

        assertThat(responses).filteredOn(r -> r.status() == TransactionStatus.AUTORISEE).hasSize(1);
        assertThat(responses).filteredOn(r -> r.declineCode() == RefusalCode.SOLDE_INSUFFISANT).hasSize(1);
        assertAccount(first.accountId(), 2_000, 8_000);
        assertThat(holdsOn(first.accountId())).isEqualTo(1);
    }

    @Test
    void many_concurrent_debits_never_spend_more_than_the_balance() throws Exception {
        IssuedCard base = fixtures.cardWithBalance(50_000);
        List<IssuedCard> cards = new ArrayList<>(List.of(base));
        for (int i = 1; i < 4; i++) {
            cards.add(fixtures.issueCard(base.accountId(), base.userId(), null, null));
        }

        // 16 débits de 10 000 pour 50 000 disponibles : exactement 5 succès, jamais de solde négatif
        List<IssuerAuthorizationResponse> responses = runConcurrently(THREADS,
                i -> decide(request(UUID.randomUUID(), cards.get(i % cards.size()), 10_000)));

        assertThat(responses).filteredOn(r -> r.status() == TransactionStatus.AUTORISEE).hasSize(5);
        assertThat(responses).filteredOn(r -> r.status() == TransactionStatus.REFUSEE)
                .allMatch(r -> r.declineCode() == RefusalCode.SOLDE_INSUFFISANT)
                .hasSize(THREADS - 5);
        assertAccount(base.accountId(), 0, 50_000);
        assertThat(holdsOn(base.accountId())).isEqualTo(5);
    }

    @Test
    void the_same_request_received_concurrently_holds_once_and_gets_one_response() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        IssuerAuthorizationRequest request = request(transactionId, card, 12_000);

        // Vide : REQUEST_IN_PROGRESS, la première demande n'était pas terminée
        List<Optional<IdempotentResponse>> results = runConcurrently(THREADS, i -> {
            try {
                return Optional.of(authorizationService.authorize(request));
            } catch (RequestInProgressException e) {
                return Optional.empty();
            }
        });

        List<IdempotentResponse> answers = results.stream().flatMap(Optional::stream).toList();
        assertThat(answers).filteredOn(r -> !r.replayed()).hasSize(1);
        IdempotentResponse replay = authorizationService.authorize(request);
        assertThat(replay.replayed()).isTrue();
        assertThat(fixtures.json(replay.body()).get("status").asText()).isEqualTo("AUTORISEE");
        assertThat(answers).allMatch(r -> r.body().equals(replay.body()) && r.status() == replay.status());
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.HOLD)).isEqualTo(1);
        assertAccount(card.accountId(), 88_000, 12_000);
    }

    @Test
    void concurrent_authorizations_of_one_card_cannot_overrun_its_daily_limit() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(1_000_000, 30_000L, 100_000L);

        // Plafond du jour 30 000, 16 demandes de 10 000 : exactement 3 passent (carte verrouillée pendant la décision)
        List<IssuerAuthorizationResponse> responses = runConcurrently(THREADS,
                i -> decide(request(UUID.randomUUID(), card, 10_000)));

        assertThat(responses).filteredOn(r -> r.status() == TransactionStatus.AUTORISEE).hasSize(3);
        assertThat(responses).filteredOn(r -> r.status() == TransactionStatus.REFUSEE)
                .allMatch(r -> r.declineCode() == RefusalCode.PLAFOND_DEPASSE);
        assertAccount(card.accountId(), 970_000, 30_000);
    }

    private IssuerAuthorizationResponse decide(IssuerAuthorizationRequest request) throws Exception {
        return objectMapper.readValue(authorizationService.authorize(request).body(), IssuerAuthorizationResponse.class);
    }

    private IssuerAuthorizationRequest request(UUID transactionId, IssuedCard card, long amount) {
        return new IssuerAuthorizationRequest(transactionId, Channel.POS, amount, "MAD",
                new MerchantData("M-CONC", "MA", "5411"),
                new CardData(card.pan(), card.expiryMonth(), card.expiryYear(), card.cvv()), null, null, Instant.now());
    }

    private long holdsOn(UUID accountId) {
        return jdbc.queryForObject("SELECT count(*) FROM ledger_entries WHERE account_id = ? AND entry_type = 'HOLD'",
                Long.class, accountId);
    }

    private void assertAccount(UUID accountId, long available, long held) {
        var account = accountRepository.findById(accountId).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(available));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(held));
    }

    @FunctionalInterface
    private interface IndexedTask<T> {
        T call(int index) throws Exception;
    }

    private <T> List<T> runConcurrently(int threads, IndexedTask<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                Callable<T> callable = () -> {
                    start.await();
                    return task.call(index);
                };
                futures.add(pool.submit(callable));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}

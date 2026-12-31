package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.service;
import static com.cartati.issuer.support.TestJwt.switchClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.common.kafka.CartatiTopics;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.domain.ReversalReason;
import com.cartati.issuer.event.ReversalResult;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.service.ReversalService;
import com.cartati.issuer.support.Contracts;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.cartati.issuer.support.Outbox;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Traitement d'un reversal, sans Kafka (la voie Kafka : ReversalKafkaIntegrationTest). */
class ReversalIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private LedgerEntryRepository ledgerRepository;

    @Autowired
    private ReversalService reversalService;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    private ReversalService.Result reverse(UUID transactionId) {
        return reversalService.reverse(transactionId, ReversalReason.ISSUER_TIMEOUT, null);
    }

    private void assertBalance(IssuedCard card, long available, long held) {
        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(available));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(held));
    }

    /** Accusés publiés pour le switch, validés contre events.yaml. */
    private List<JsonNode> acknowledgements(UUID transactionId) throws Exception {
        List<Outbox.Row> rows = Outbox.of(jdbc, transactionId, CartatiTopics.PAYMENT_STATUS);
        for (Outbox.Row row : rows) {
            Contracts.assertValidEvent(CartatiTopics.PAYMENT_STATUS, row.payload());
        }
        return rows.stream().map(row -> {
            try {
                return objectMapper.readTree(row.payload());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }).toList();
    }

    @Test
    @Disabled("Contrat absent du dépôt : events.yaml")
    void reversing_an_authorization_releases_the_hold_and_acknowledges_it() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 12_550, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));
        assertBalance(card, 87_450, 12_550);

        assertThat(reverse(transactionId)).isEqualTo(result("RELEASED", "ANNULEE"));

        assertBalance(card, 100_000, 0);
        var release = ledgerRepository.findByOperationIdAndType(transactionId, LedgerEntryType.RELEASE).orElseThrow();
        assertThat(release.getAmount()).isEqualTo(Money.ofCents(12_550));
        List<JsonNode> acks = acknowledgements(transactionId);
        assertThat(acks).singleElement().satisfies(ack -> {
            assertThat(ack.get("source").asText()).isEqualTo("ISSUER");
            assertThat(ack.get("status").asText()).isEqualTo("ANNULEE");
            assertThat(ack.get("reversalResult").asText()).isEqualTo("RELEASED");
            assertThat(ack.get("issuerId").asText()).isEqualTo("BANK_C");
            assertThat(ack.get("amount").asLong()).isEqualTo(12_550);
        });
    }

    @Test
    @Disabled("Contrat absent du dépôt : events.yaml")
    void a_second_reversal_releases_nothing_more_but_is_acknowledged_again() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 5_000, "POS");

        assertThat(reverse(transactionId)).isEqualTo(result("RELEASED", "ANNULEE"));
        assertThat(reverse(transactionId)).isEqualTo(result("ALREADY_REVERSED", "ANNULEE"));

        assertBalance(card, 100_000, 0);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.RELEASE)).isEqualTo(1);
        assertThat(acknowledgements(transactionId)).extracting(ack -> ack.get("reversalResult").asText())
                .containsExactly("RELEASED", "ALREADY_REVERSED");
    }

    @Test
    @Disabled("Contrat absent du dépôt : events.yaml")
    void a_reversal_before_its_authorization_leaves_a_tombstone_and_the_late_authorization_debits_nothing()
            throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();

        assertThat(reverse(transactionId)).isEqualTo(result("TOMBSTONED", "ANNULEE"));
        assertThat(reverse(transactionId)).isEqualTo(result("ALREADY_REVERSED", "ANNULEE"));
        fixtures.authorize(transactionId, card, 5_000, "POS")
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("BANQUE_INDISPONIBLE"));

        assertBalance(card, 100_000, 0);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.HOLD)).isZero();
        assertThat(acknowledgements(transactionId)).first()
                .satisfies(ack -> assertThat(ack.get("reversalResult").asText()).isEqualTo("TOMBSTONED"));
    }

    @Test
    @Disabled("Contrat absent du dépôt : events.yaml")
    void a_refused_transaction_has_nothing_to_release() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(1_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 5_000, "POS").andExpect(jsonPath("$.declineCode").value("SOLDE_INSUFFISANT"));

        assertThat(reverse(transactionId)).isEqualTo(result("NOTHING_TO_RELEASE", "REFUSEE"));
        assertBalance(card, 1_000, 0);
        assertThat(acknowledgements(transactionId)).singleElement()
                .satisfies(ack -> assertThat(ack.get("refusalCode").asText()).isEqualTo("SOLDE_INSUFFISANT"));
    }

    @Test
    void a_payment_still_waiting_for_its_otp_is_cancelled_and_its_otp_no_longer_authorizes() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 5_000, "ECOMMERCE").andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"));

        assertThat(reverse(transactionId)).isEqualTo(result("NOTHING_TO_RELEASE", "ANNULEE"));
        fixtures.verifyOtp(transactionId, "123456")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
        assertBalance(card, 100_000, 0);
    }

    /** Le reversal n'existe plus que par Kafka : aucun appelant ne peut en demander un en HTTP. */
    @Test
    void no_caller_can_ask_for_a_reversal_over_http() throws Exception {
        UUID transactionId = UUID.randomUUID();
        String body = "{\"transactionId\":\"" + transactionId + "\",\"reason\":\"ISSUER_TIMEOUT\","
                + "\"requestedAt\":\"" + Instant.now() + "\"}";
        mvc.perform(post("/api/issuer/reversals").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        for (RequestPostProcessor caller : List.of(switchClient(), service())) {
            mvc.perform(post("/api/issuer/reversals").with(caller).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/issuer/reversals").with(client(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        assertThat(Outbox.of(jdbc, transactionId)).isEmpty();
    }

    private static ReversalService.Result result(String result, String status) {
        return new ReversalService.Result(ReversalResult.valueOf(result), TransactionStatus.valueOf(status));
    }
}

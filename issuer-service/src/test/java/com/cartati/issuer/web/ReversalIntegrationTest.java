package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import org.springframework.test.web.servlet.ResultActions;

import com.cartati.issuer.common.kafka.CartatiTopics;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.support.Contracts;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.cartati.issuer.support.Outbox;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Reversal par la voie HTTP ; même traitement que par Kafka (ReversalKafkaIntegrationTest). */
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

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    private ResultActions reverse(UUID transactionId) throws Exception {
        return mvc.perform(post("/api/issuer/reversals").with(service())
                .header("X-Transaction-Id", transactionId.toString())
                .header("Idempotency-Key", transactionId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"" + transactionId + "\",\"reason\":\"ISSUER_TIMEOUT\","
                        + "\"requestedAt\":\"" + Instant.now() + "\"}"));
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

        reverse(transactionId)
                .andExpect(status().isOk())
                .andExpect(header().string("X-Transaction-Id", transactionId.toString()))
                .andExpect(jsonPath("$.result").value("RELEASED"))
                .andExpect(jsonPath("$.status").value("ANNULEE"))
                .andExpect(jsonPath("$.processedAt").exists());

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

        reverse(transactionId).andExpect(jsonPath("$.result").value("RELEASED"));
        reverse(transactionId).andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("ALREADY_REVERSED"))
                .andExpect(jsonPath("$.status").value("ANNULEE"));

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

        reverse(transactionId).andExpect(jsonPath("$.result").value("TOMBSTONED"))
                .andExpect(jsonPath("$.status").value("ANNULEE"));
        reverse(transactionId).andExpect(jsonPath("$.result").value("ALREADY_REVERSED"));
        fixtures.authorize(transactionId, card, 5_000, "POS")
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("BANQUE_INDISPONIBLE"));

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
        fixtures.authorize(transactionId, card, 5_000, "POS").andExpect(jsonPath("$.refusalCode").value("SOLDE_INSUFFISANT"));

        reverse(transactionId).andExpect(jsonPath("$.result").value("NOTHING_TO_RELEASE"))
                .andExpect(jsonPath("$.status").value("REFUSEE"));
        assertBalance(card, 1_000, 0);
        assertThat(acknowledgements(transactionId)).singleElement()
                .satisfies(ack -> assertThat(ack.get("refusalCode").asText()).isEqualTo("SOLDE_INSUFFISANT"));
    }

    @Test
    void a_payment_still_waiting_for_its_otp_is_cancelled_and_its_otp_no_longer_authorizes() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 5_000, "ECOMMERCE").andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"));

        reverse(transactionId).andExpect(jsonPath("$.result").value("NOTHING_TO_RELEASE"))
                .andExpect(jsonPath("$.status").value("ANNULEE"));
        mvc.perform(post("/api/issuer/otp/verify").with(service())
                        .header("X-Transaction-Id", transactionId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\",\"otp\":\"123456\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ANNULEE"));
        assertBalance(card, 100_000, 0);
    }

    @Test
    void a_reversal_needs_a_service_token_and_consistent_identifiers() throws Exception {
        UUID transactionId = UUID.randomUUID();
        String body = "{\"transactionId\":\"" + transactionId + "\",\"reason\":\"ISSUER_TIMEOUT\","
                + "\"requestedAt\":\"" + Instant.now() + "\"}";
        mvc.perform(post("/api/issuer/reversals").with(client(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/issuer/reversals").with(service()).header("X-Transaction-Id", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/issuer/reversals").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\",\"reason\":\"PARCE_QUE\"}"))
                .andExpect(status().isBadRequest());
        assertThat(Outbox.of(jdbc, transactionId)).isEmpty();
    }
}

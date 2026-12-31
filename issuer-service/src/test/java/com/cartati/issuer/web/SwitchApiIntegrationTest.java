package com.cartati.issuer.web;

import static com.cartati.issuer.support.IssuerFixtures.authorizationBody;
import static com.cartati.issuer.support.IssuerFixtures.walletBody;
import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.service;
import static com.cartati.issuer.support.TestJwt.switchClient;
import static com.cartati.issuer.support.TestJwt.testSecret;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.domain.ReversalReason;
import com.cartati.issuer.service.ReversalService;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.cartati.issuer.support.Outbox;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Règles du contrat ABC communes aux routes du switch : moyen de paiement, idempotence, en-têtes, accès, erreurs. */
class SwitchApiIntegrationTest extends PostgresIntegrationTest {

    private static final String AUTHORIZATIONS = "/api/issuer/authorizations";
    private static final String UUID_PATTERN = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final String CORRELATION_ID = "9d0c1b2a-3f4e-4d5c-8b6a-7f8e9d0c1b2a";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private ReversalService reversalService;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    // ------------------------------------------------------------------ moyen de paiement

    @Test
    void a_pos_payment_needs_no_cvv() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = UUID.randomUUID();
        fixtures.authorize(tx, authorizationBody(tx, card.pan(), null, card.expiryMonth(), card.expiryYear(), 1_000, "POS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        assertThat(jdbc.queryForMap("SELECT merchant_country, merchant_category_code FROM authorizations "
                + "WHERE transaction_id = ?", tx)).containsEntry("merchant_country", "MA")
                .containsEntry("merchant_category_code", "5411");
    }

    @Test
    void a_card_reference_pays_without_card_data_but_follows_every_other_rule() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        String cardRef = cardRef(card);
        assertThat(cardRef).matches("cr_[0-9a-f]{32}");

        UUID tx = UUID.randomUUID();
        fixtures.authorize(tx, walletBody(tx, cardRef, 4_000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.maskedPan").value(masked(card)));
        UUID tooMuch = UUID.randomUUID();
        fixtures.authorize(tooMuch, walletBody(tooMuch, cardRef, 6_001))
                .andExpect(jsonPath("$.declineCode").value("SOLDE_INSUFFISANT"));
        mvc.perform(post("/api/issuer/cards/" + card.cardId() + "/block").with(client(card.userId()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"LOST\"}")).andExpect(status().isOk());
        UUID blocked = UUID.randomUUID();
        fixtures.authorize(blocked, walletBody(blocked, cardRef, 1_000))
                .andExpect(jsonPath("$.declineCode").value("CARTE_BLOQUEE"));

        UUID unknown = UUID.randomUUID();
        fixtures.authorize(unknown, walletBody(unknown, "cr_00000000000000000000000000000000", 1_000))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CARD"));
        assertNothingStored(unknown);
    }

    @Test
    void a_late_wallet_payment_after_its_reversal_is_refused_with_its_masked_pan() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        UUID tx = UUID.randomUUID();
        reversalService.reverse(tx, ReversalReason.ISSUER_TIMEOUT, 1_000L);

        fixtures.authorize(tx, walletBody(tx, cardRef(card), 1_000))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.declineCode").value("BANQUE_INDISPONIBLE"))
                .andExpect(jsonPath("$.declineDetail").value("REVERSAL_ALREADY_RECEIVED"))
                .andExpect(jsonPath("$.maskedPan").value(masked(card)));
    }

    @Test
    void exactly_one_payment_means_matching_the_channel_is_required() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        String cardRef = cardRef(card);
        UUID tx = UUID.randomUUID();
        String pos = authorizationBody(tx, card, 1_000, "POS");
        String wallet = walletBody(tx, cardRef, 1_000);
        String both = "\"cardRef\":\"" + cardRef + "\",\"requestedAt\"";

        for (String body : List.of(
                pos.replace("\"requestedAt\"", both),
                pos.replace("\"POS\"", "\"WALLET\""),
                pos.replace("\"POS\"", "\"WALLET\"").replace("\"requestedAt\"", both),
                wallet.replace("\"WALLET\"", "\"POS\""),
                wallet.replace("\"WALLET\"", "\"ECOMMERCE\""),
                wallet.replace("\"cardRef\":\"" + cardRef + "\"", "\"cardRef\":null"))) {
            expectError(fixtures.authorize(tx, body), 400, "INVALID_REQUEST");
        }
        assertNothingStored(tx);
    }

    // ------------------------------------------------------------------ validation

    @Test
    void each_invalid_field_has_its_contract_code_and_the_error_names_the_transaction() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        UUID tx = UUID.randomUUID();
        String body = authorizationBody(tx, card, 1_000, "POS");
        String wrongLuhn = card.pan().substring(0, 15) + (char) ('0' + (card.pan().charAt(15) - '0' + 1) % 10);
        Map<String, String> cases = Map.ofEntries(
                Map.entry(body.replace("\"amount\":1000", "\"amount\":12.5"), "INVALID_AMOUNT"),
                Map.entry(body.replace("\"amount\":1000", "\"amount\":\"1000\""), "INVALID_AMOUNT"),
                Map.entry(body.replace("\"amount\":1000", "\"amount\":0"), "INVALID_AMOUNT"),
                Map.entry(body.replace("\"amount\":1000,", ""), "INVALID_AMOUNT"),
                Map.entry(body.replace(card.pan(), wrongLuhn), "INVALID_CARD"),
                Map.entry(body.replace(card.pan(), "1234"), "INVALID_CARD"),
                Map.entry(body.replace("\"expiryMonth\":" + card.expiryMonth(), "\"expiryMonth\":13"), "INVALID_CARD"),
                Map.entry(body.replace("\"cvv\":\"" + card.cvv() + "\"", "\"cvv\":\"12\""), "INVALID_CARD"),
                Map.entry(walletBody(tx, "cr_???", 1_000), "INVALID_CARD"),
                Map.entry(body.replace("\"POS\"", "\"MOTO\""), "UNSUPPORTED_CHANNEL"),
                Map.entry(body.replace("\"channel\":\"POS\",", ""), "INVALID_REQUEST"),
                Map.entry(body.replace("\"currency\":\"MAD\"", "\"currency\":\"EUR\""), "INVALID_REQUEST"),
                Map.entry(body.replace("\"currency\":\"MAD\",", ""), "INVALID_REQUEST"),
                Map.entry(body.replace("\"country\":\"MA\",", ""), "INVALID_REQUEST"),
                Map.entry(body.replace("\"5411\"", "\"54\""), "INVALID_REQUEST"),
                Map.entry(body.replace("\"requestedAt\"", "\"issuerId\":\"BANK_X\",\"requestedAt\""), "INVALID_REQUEST"),
                Map.entry("{", "INVALID_REQUEST"));

        for (Map.Entry<String, String> invalid : cases.entrySet()) {
            String response = expectError(fixtures.authorize(tx, invalid.getKey()), 400, invalid.getValue())
                    .andExpect(jsonPath("$.transactionId").value(tx.toString()))
                    .andReturn().getResponse().getContentAsString();
            assertThat(response).doesNotContain(card.pan()).doesNotContain(wrongLuhn);
        }
        assertNothingStored(tx);
        // Un champ inconnu et le bon émetteur sont acceptés
        fixtures.authorize(tx, body.replace("\"requestedAt\"", "\"issuerId\":\"BANK_C\",\"nouveau\":1,\"requestedAt\""))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ idempotence

    @Test
    void the_idempotency_key_is_required_on_the_five_posts_and_equals_its_identifier() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        UUID tx = UUID.randomUUID();
        UUID operation = UUID.randomUUID();
        String operationBody = "{\"operationId\":\"" + operation + "\",\"amount\":1000}";
        Map<String, String> bodies = Map.of(
                AUTHORIZATIONS, authorizationBody(tx, card, 1_000, "POS"),
                AUTHORIZATIONS + "/" + tx + "/otp", "{\"otp\":\"123456\"}",
                AUTHORIZATIONS + "/" + tx + "/capture", operationBody,
                AUTHORIZATIONS + "/" + tx + "/cancel", operationBody,
                AUTHORIZATIONS + "/" + tx + "/refunds", operationBody);

        for (Map.Entry<String, String> call : bodies.entrySet()) {
            MockHttpServletRequestBuilder request = post(call.getKey()).with(switchClient())
                    .contentType(MediaType.APPLICATION_JSON).content(call.getValue());
            expectError(mvc.perform(request), 400, "IDEMPOTENCY_KEY_MISSING")
                    .andExpect(jsonPath("$.transactionId").value(tx.toString()));
            expectError(mvc.perform(request.header("Idempotency-Key", UUID.randomUUID().toString())), 400,
                    "INVALID_REQUEST");
        }
        assertNothingStored(tx);
    }

    @Test
    void replaying_the_authorization_after_its_capture_returns_the_original_decision() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = UUID.randomUUID();
        String body = authorizationBody(tx, card, 5_000, "POS");
        String first = fixtures.authorize(tx, body).andReturn().getResponse().getContentAsString();
        fixtures.capture(tx, 5_000).andExpect(status().isOk());

        // requestedAt change à chaque envoi et ne compte pas dans l'empreinte
        String later = body.replaceAll("\"requestedAt\":\"[^\"]+\"", "\"requestedAt\":\"" + Instant.EPOCH + "\"");
        String replay = fixtures.authorize(tx, later)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(replay).isEqualTo(first);

        mvc.perform(get(AUTHORIZATIONS + "/" + tx).with(switchClient()))
                .andExpect(jsonPath("$.length()").value(11))
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.declineCode").value(nullValue()))
                .andExpect(jsonPath("$.decidedAt").value(objectMapper.readTree(first).get("decidedAt").asText()))
                .andExpect(jsonPath("$.capturedAmount").value(5_000))
                .andExpect(jsonPath("$.refundedAmount").value(0));
    }

    @Test
    void any_different_business_field_under_the_same_key_is_refused() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = UUID.randomUUID();
        String body = authorizationBody(tx, card, 5_000, "POS");
        fixtures.authorize(tx, body).andExpect(status().isOk());

        for (String other : List.of(
                body.replace("\"amount\":5000", "\"amount\":5001"),
                body.replace("M-0001", "M-0002"),
                body.replace("\"5411\"", "\"5412\""),
                body.replace(",\"cvv\":\"" + card.cvv() + "\"", ""),
                body.replace("\"requestedAt\"", "\"issuerId\":\"BANK_C\",\"requestedAt\""))) {
            expectError(fixtures.authorize(tx, other), 409, "IDEMPOTENCY_KEY_REUSED");
        }
        UUID operation = UUID.randomUUID();
        fixtures.capture(operation, tx, 5_000).andExpect(status().isOk());
        expectError(fixtures.capture(operation, UUID.randomUUID(), 5_000), 409, "IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void a_request_still_being_processed_is_answered_at_once() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = UUID.randomUUID();
        try (Connection other = dataSource.getConnection()) {
            other.setAutoCommit(false);
            try (PreparedStatement lock = other.prepareStatement(
                    "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))")) {
                lock.setString(1, "AUTHORIZATION|" + tx);
                lock.execute();
            }
            expectError(fixtures.authorize(tx, card, 1_000, "POS"), 409, "REQUEST_IN_PROGRESS")
                    .andExpect(header().string("Retry-After", "1"));
            other.rollback();
        }
        fixtures.authorize(tx, card, 1_000, "POS").andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
    }

    @Test
    void an_error_is_not_stored_so_the_same_key_can_succeed_later() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = UUID.randomUUID();
        UUID operation = UUID.randomUUID();
        expectError(fixtures.cancel(operation, tx), 404, "TRANSACTION_NOT_FOUND");
        fixtures.authorize(tx, card, 1_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        fixtures.cancel(operation, tx).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ANNULEE"));
    }

    // ------------------------------------------------------------------ annulation

    @Test
    void a_cancel_releases_the_hold_once_and_publishes_nothing() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        UUID tx = UUID.randomUUID();
        fixtures.authorize(tx, card, 4_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));
        UUID operation = UUID.randomUUID();

        String first = fixtures.cancel(operation, tx)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$.operationId").value(operation.toString()))
                .andExpect(jsonPath("$.operationType").value("CANCEL"))
                .andExpect(jsonPath("$.status").value("ANNULEE"))
                .andExpect(jsonPath("$.capturedAmount").value(0))
                .andReturn().getResponse().getContentAsString();
        assertThat(fixtures.cancel(operation, tx).andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString()).isEqualTo(first);
        expectError(fixtures.cancel(UUID.randomUUID(), tx), 409, "ILLEGAL_TRANSITION");

        assertThat(jdbc.queryForMap("SELECT available, held FROM accounts WHERE id = ?", card.accountId()))
                .containsEntry("available", 10_000L).containsEntry("held", 0L);
        assertThat(Outbox.of(jdbc, tx)).isEmpty();
    }

    @Test
    void an_unknown_or_undecided_transaction_cannot_be_cancelled_and_leaves_no_tombstone() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        UUID unknown = UUID.randomUUID();
        expectError(fixtures.cancel(UUID.randomUUID(), unknown), 404, "TRANSACTION_NOT_FOUND")
                .andExpect(jsonPath("$.transactionId").value(unknown.toString()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reversal_tombstones WHERE transaction_id = ?", Long.class,
                unknown)).isZero();
        fixtures.authorize(unknown, card, 1_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        UUID awaitingOtp = UUID.randomUUID();
        fixtures.authorize(awaitingOtp, card, 1_000, "ECOMMERCE").andExpect(jsonPath("$.status").value("EN_ATTENTE"));
        expectError(fixtures.cancel(UUID.randomUUID(), awaitingOtp), 409, "ILLEGAL_TRANSITION");
    }

    // ------------------------------------------------------------------ accès

    @Test
    void the_switch_routes_accept_only_the_switch_and_its_secret() throws Exception {
        UUID tx = UUID.randomUUID();
        List<MockHttpServletRequestBuilder> routes = List.of(get(AUTHORIZATIONS + "/" + tx), post(AUTHORIZATIONS),
                post(AUTHORIZATIONS + "/" + tx + "/otp"), post(AUTHORIZATIONS + "/" + tx + "/capture"),
                post(AUTHORIZATIONS + "/" + tx + "/cancel"), post(AUTHORIZATIONS + "/" + tx + "/refunds"));
        for (MockHttpServletRequestBuilder route : routes) {
            expectError(mvc.perform(route), 401, "UNAUTHENTICATED");
        }
        expectError(callAs(switchClient("faux")), 401, "UNAUTHENTICATED");
        expectError(mvc.perform(get(AUTHORIZATIONS + "/" + tx).header("X-Client-Id", "SWITCH-SERVICE")), 401,
                "UNAUTHENTICATED");
        expectError(mvc.perform(get(AUTHORIZATIONS + "/" + tx).header("X-Client-Id", "TOKEN-SERVICE")
                .header("X-Client-Secret", testSecret("cartati.security.switch-client-secret"))), 401, "UNAUTHENTICATED");
        for (RequestPostProcessor caller : List.of(service(), agent(), client(UUID.randomUUID()))) {
            expectError(callAs(caller), 403, "FORBIDDEN");
        }
        expectError(callAs(switchClient()), 404, "TRANSACTION_NOT_FOUND");
    }

    @Test
    void the_switch_has_access_to_no_other_business_route() throws Exception {
        for (String route : List.of("/api/issuer/cardholders/me", "/api/issuer/accounts/" + UUID.randomUUID(),
                "/api/issuer/cards/" + UUID.randomUUID(), "/api/issuer/notifications", "/api/issuer/reconciliations")) {
            expectError(mvc.perform(get(route).with(switchClient())), 403, "FORBIDDEN");
        }
    }

    // ------------------------------------------------------------------ corrélation

    @Test
    void the_correlation_id_is_kept_or_generated_in_every_response() throws Exception {
        mvc.perform(get(AUTHORIZATIONS + "/" + UUID.randomUUID()).with(switchClient())
                        .header("X-Correlation-Id", CORRELATION_ID))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Correlation-Id", CORRELATION_ID))
                .andExpect(jsonPath("$.correlationId").value(CORRELATION_ID))
                .andExpect(jsonPath("$.title").value("Transaction inconnue"));
        // 401 et 403 sont rendus par la sécurité, après le filtre de corrélation
        mvc.perform(get(AUTHORIZATIONS + "/" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("X-Correlation-Id", matchesPattern(UUID_PATTERN)));
        mvc.perform(get(AUTHORIZATIONS + "/" + UUID.randomUUID()).with(agent())
                        .header("X-Correlation-Id", CORRELATION_ID))
                .andExpect(status().isForbidden())
                .andExpect(header().string("X-Correlation-Id", CORRELATION_ID));
        assertThat(MDC.get("correlationId")).isNull();
        assertThat(MDC.get("transactionId")).isNull();
    }

    @Test
    void a_correlation_id_that_is_not_a_uuid_is_refused() throws Exception {
        expectError(mvc.perform(get(AUTHORIZATIONS + "/" + UUID.randomUUID()).with(switchClient())
                .header("X-Correlation-Id", "abc")), 400, "INVALID_REQUEST")
                .andExpect(header().string("X-Correlation-Id", not("abc")));
        assertThat(MDC.get("correlationId")).isNull();
    }

    private ResultActions callAs(RequestPostProcessor caller) throws Exception {
        return mvc.perform(get(AUTHORIZATIONS + "/" + UUID.randomUUID()).with(caller));
    }

    /** ProblemDetail complet : code, titre et corrélation, la même que dans l'en-tête. */
    private static ResultActions expectError(ResultActions result, int status, String code) throws Exception {
        String correlationId = result.andReturn().getResponse().getHeader("X-Correlation-Id");
        assertThat(correlationId).matches(UUID_PATTERN);
        return result.andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.correlationId").value(correlationId));
    }

    private void assertNothingStored(UUID transactionId) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM authorizations WHERE transaction_id = ?", Long.class,
                transactionId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_records WHERE idempotency_key LIKE ?",
                Long.class, transactionId + "%")).isZero();
    }

    private String cardRef(IssuedCard card) {
        return jdbc.queryForObject("SELECT card_ref FROM cards WHERE id = ?", String.class, card.cardId());
    }

    private static String masked(IssuedCard card) {
        return card.pan().substring(0, 6) + "******" + card.pan().substring(12);
    }
}

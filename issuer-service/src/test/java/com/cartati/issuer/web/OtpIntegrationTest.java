package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.switchClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 3D Secure simplifié de bout en bout : autorisation ECOMMERCE, SMS simulé, vérification, rejeu. */
class OtpIntegrationTest extends PostgresIntegrationTest {

    private static final Pattern OTP_IN_SMS = Pattern.compile("code de paiement est (\\d{6})");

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

    @Test
    void an_online_payment_waits_for_the_otp_then_holds_the_amount() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();

        fixtures.authorize(transactionId, card, 25_000, "ECOMMERCE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"))
                .andExpect(jsonPath("$.otpAttemptsRemaining").value(3))
                .andExpect(jsonPath("$.declineCode").value(nullValue()));
        // Aucune provision avant l'OTP
        assertBalance(card, 100_000, 0);

        // Le code arrive dans la boîte SMS du porteur, et seulement la sienne
        mvc.perform(get("/api/issuer/notifications").with(client(card.userId())))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.content[0].type").value("OTP"))
                .andExpect(jsonPath("$.content[0].transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/issuer/notifications").with(client(UUID.randomUUID())))
                .andExpect(jsonPath("$.totalElements").value(0));

        fixtures.verifyOtp(transactionId, latestOtp(card))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.pendingReason").value(nullValue()))
                .andExpect(jsonPath("$.otpAttemptsRemaining").value(nullValue()));
        assertBalance(card, 75_000, 25_000);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.HOLD)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT authorization_code FROM authorizations WHERE transaction_id = ?",
                String.class, transactionId)).matches("[A-Z0-9]{6}");

        // Idempotent : la décision est rejouée, sans second débit
        fixtures.verifyOtp(transactionId, latestOtp(card))
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        mvc.perform(get("/api/issuer/authorizations/" + transactionId).with(switchClient()))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        assertBalance(card, 75_000, 25_000);
    }

    @Test
    void wrong_codes_consume_attempts_that_survive_between_calls_then_the_payment_is_refused() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 10_000, "ECOMMERCE");
        String good = latestOtp(card);
        List<String> wrong = wrongCodes(good, 3);

        fixtures.verifyOtp(transactionId, wrong.get(0)).andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.otpAttemptsRemaining").value(2));
        fixtures.verifyOtp(transactionId, wrong.get(1)).andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.otpAttemptsRemaining").value(1));
        // L'essai consommé est bien enregistré en base (pas annulé par un rollback)
        assertThat(jdbc.queryForObject("SELECT attempts_left FROM otp_challenges WHERE transaction_id = ?",
                Integer.class, transactionId)).isEqualTo(1);
        fixtures.verifyOtp(transactionId, wrong.get(2)).andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("OTP_INVALIDE"));

        // Le bon code ne sert plus à rien : la transaction n'attend plus d'OTP
        fixtures.verifyOtp(transactionId, good).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
        // Le dernier code faux, lui, est rejoué
        fixtures.verifyOtp(transactionId, wrong.get(2)).andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("OTP_INVALIDE"));
        assertBalance(card, 100_000, 0);
    }

    @Test
    void an_expired_code_is_refused_even_if_it_is_right() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 10_000, "ECOMMERCE");
        jdbc.update("UPDATE otp_challenges SET expires_at = now() - interval '1 second' WHERE transaction_id = ?",
                transactionId);

        fixtures.verifyOtp(transactionId, latestOtp(card))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("OTP_INVALIDE"));
        assertBalance(card, 100_000, 0);
    }

    @Test
    void the_same_wrong_code_sent_twice_consumes_only_one_attempt() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 10_000, "ECOMMERCE");
        String good = latestOtp(card);
        List<String> wrong = wrongCodes(good, 2);

        String first = fixtures.verifyOtp(transactionId, wrong.get(0))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.otpAttemptsRemaining").value(2))
                .andReturn().getResponse().getContentAsString();
        String replay = fixtures.verifyOtp(transactionId, wrong.get(0))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();
        assertThat(replay).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT attempts_left FROM otp_challenges WHERE transaction_id = ?",
                Integer.class, transactionId)).isEqualTo(2);

        // Un autre code faux est un nouvel essai ; le bon code passe encore au dernier
        fixtures.verifyOtp(transactionId, wrong.get(1)).andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.otpAttemptsRemaining").value(1));
        fixtures.verifyOtp(transactionId, good).andExpect(jsonPath("$.status").value("AUTORISEE"));
        assertBalance(card, 90_000, 10_000);
    }

    @Test
    void the_card_is_checked_before_sending_a_code_and_the_balance_after_it() throws Exception {
        IssuedCard blocked = fixtures.cardWithBalance(100_000);
        mvc.perform(post("/api/issuer/cards/" + blocked.cardId() + "/block").with(client(blocked.userId()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"STOLEN\"}"));
        fixtures.authorize(UUID.randomUUID(), blocked, 1_000, "ECOMMERCE")
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("CARTE_BLOQUEE"));
        mvc.perform(get("/api/issuer/notifications").with(client(blocked.userId())))
                .andExpect(jsonPath("$.totalElements").value(0));

        // Le solde n'est pas lu avant l'OTP : il est contrôlé par l'UPDATE conditionnel, après
        IssuedCard poor = fixtures.cardWithBalance(500);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, poor, 1_000, "ECOMMERCE")
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"));
        fixtures.verifyOtp(transactionId, latestOtp(poor))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("SOLDE_INSUFFISANT"));
        assertBalance(poor, 500, 0);
    }

    @Test
    void a_duplicate_online_request_replays_the_pending_answer_without_a_new_sms() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        String body = IssuerFixtures.authorizationBody(transactionId, card, 10_000, "ECOMMERCE");
        fixtures.authorize(transactionId, body);

        fixtures.authorize(transactionId, body)
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"))
                .andExpect(jsonPath("$.otpAttemptsRemaining").value(3));
        mvc.perform(get("/api/issuer/notifications").with(client(card.userId())))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/issuer/authorizations/" + transactionId).with(switchClient()))
                .andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"))
                .andExpect(jsonPath("$.otpAttemptsRemaining").value(3));
    }

    @Test
    void otp_operations_need_a_pending_online_transaction() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID posTransaction = UUID.randomUUID();
        fixtures.authorize(posTransaction, card, 1_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        fixtures.verifyOtp(posTransaction, "123456")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
        fixtures.verifyOtp(UUID.randomUUID(), "123456")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
        fixtures.verifyOtp(posTransaction, "12345")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post("/api/issuer/authorizations/" + posTransaction + "/otp").with(client(card.userId()))
                        .header("Idempotency-Key", posTransaction.toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"otp\":\"123456\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/issuer/notifications").with(switchClient()))
                .andExpect(status().isForbidden());
    }

    /** {@code count} codes faux, tous différents : le même code renvoyé serait un rejeu. */
    private static List<String> wrongCodes(String good, int count) {
        return Stream.of("000000", "111111", "222222", "333333").filter(code -> !code.equals(good)).limit(count).toList();
    }

    /** Le porteur lit son dernier SMS dans l'app : seul endroit où l'OTP apparaît en clair. */
    private String latestOtp(IssuedCard card) throws Exception {
        String body = mvc.perform(get("/api/issuer/notifications").with(client(card.userId())))
                .andReturn().getResponse().getContentAsString();
        JsonNode latest = fixtures.json(body).at("/content/0/message");
        Matcher matcher = OTP_IN_SMS.matcher(latest.asText());
        assertThat(matcher.find()).as("SMS d'OTP").isTrue();
        return matcher.group(1);
    }

    private void assertBalance(IssuedCard card, long available, long held) {
        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(available));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(held));
    }
}

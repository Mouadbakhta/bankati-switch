package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** 3D Secure simplifié de bout en bout : autorisation ECOMMERCE, SMS simulé, vérification, renvoi. */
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
                .andExpect(jsonPath("$.otpAttemptsLeft").value(3))
                .andExpect(jsonPath("$.otpExpiresAt").exists())
                .andExpect(jsonPath("$.authorizationCode").doesNotExist());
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

        verify(transactionId, latestOtp(card))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.authorizationCode").exists())
                .andExpect(jsonPath("$.pendingReason").doesNotExist())
                .andExpect(jsonPath("$.otpAttemptsLeft").doesNotExist());
        assertBalance(card, 75_000, 25_000);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.HOLD)).isEqualTo(1);

        // Idempotent : la décision est rejouée, sans second débit
        verify(transactionId, latestOtp(card))
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        mvc.perform(get("/api/issuer/authorizations/" + transactionId).with(service()))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        assertBalance(card, 75_000, 25_000);
    }

    @Test
    void wrong_codes_consume_attempts_that_survive_between_calls_then_the_payment_is_refused() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 10_000, "ECOMMERCE");
        String good = latestOtp(card);
        String wrong = good.equals("000000") ? "111111" : "000000";

        verify(transactionId, wrong).andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.otpAttemptsLeft").value(2));
        verify(transactionId, wrong).andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.otpAttemptsLeft").value(1));
        // L'essai consommé est bien enregistré en base (pas annulé par un rollback)
        assertThat(jdbc.queryForObject("SELECT attempts_left FROM otp_challenges WHERE transaction_id = ?",
                Integer.class, transactionId)).isEqualTo(1);
        verify(transactionId, wrong).andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("OTP_INVALIDE"));

        // Le bon code ne sert plus à rien : la décision est rejouée
        verify(transactionId, good).andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("OTP_INVALIDE"));
        assertBalance(card, 100_000, 0);
    }

    @Test
    void an_expired_code_is_refused_even_if_it_is_right() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 10_000, "ECOMMERCE");
        jdbc.update("UPDATE otp_challenges SET expires_at = now() - interval '1 second' WHERE transaction_id = ?",
                transactionId);

        verify(transactionId, latestOtp(card))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("OTP_INVALIDE"));
        assertBalance(card, 100_000, 0);
    }

    @Test
    void a_resent_code_replaces_the_old_one_without_giving_attempts_back() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 10_000, "ECOMMERCE");
        String first = latestOtp(card);
        String wrong = first.equals("000000") ? "111111" : "000000";
        verify(transactionId, wrong).andExpect(jsonPath("$.otpAttemptsLeft").value(2));

        mvc.perform(post("/api/issuer/otp/challenge").with(service())
                        .header("X-Transaction-Id", transactionId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.otpAttemptsLeft").value(2))
                .andExpect(jsonPath("$.otpExpiresAt").exists());
        String second = latestOtp(card);

        if (!second.equals(first)) {
            // L'ancien code est invalidé (et l'essai est consommé)
            verify(transactionId, first).andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                    .andExpect(jsonPath("$.otpAttemptsLeft").value(1));
        }
        verify(transactionId, second).andExpect(jsonPath("$.status").value("AUTORISEE"));
        assertBalance(card, 90_000, 10_000);
    }

    @Test
    void the_card_is_checked_before_sending_a_code_and_the_balance_after_it() throws Exception {
        IssuedCard blocked = fixtures.cardWithBalance(100_000);
        mvc.perform(post("/api/issuer/cards/" + blocked.cardId() + "/block").with(client(blocked.userId()))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"STOLEN\"}"));
        fixtures.authorize(UUID.randomUUID(), blocked, 1_000, "ECOMMERCE")
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("CARTE_BLOQUEE"));
        mvc.perform(get("/api/issuer/notifications").with(client(blocked.userId())))
                .andExpect(jsonPath("$.totalElements").value(0));

        // Le solde n'est pas lu avant l'OTP : il est contrôlé par l'UPDATE conditionnel, après
        IssuedCard poor = fixtures.cardWithBalance(500);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, poor, 1_000, "ECOMMERCE")
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"));
        verify(transactionId, latestOtp(poor))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("SOLDE_INSUFFISANT"));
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
                .andExpect(jsonPath("$.otpAttemptsLeft").value(3));
        mvc.perform(get("/api/issuer/notifications").with(client(card.userId())))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/issuer/authorizations/" + transactionId).with(service()))
                .andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"))
                .andExpect(jsonPath("$.otpAttemptsLeft").value(3));
    }

    @Test
    void otp_operations_need_a_pending_online_transaction() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID posTransaction = UUID.randomUUID();
        fixtures.authorize(posTransaction, card, 1_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        mvc.perform(post("/api/issuer/otp/challenge").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + posTransaction + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OTP_NON_ATTENDU"));
        verify(UUID.randomUUID(), "123456")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_INCONNUE"));
        mvc.perform(post("/api/issuer/otp/verify").with(service()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + posTransaction + "\",\"otp\":\"12345\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(post("/api/issuer/otp/verify").with(client(card.userId())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + posTransaction + "\",\"otp\":\"123456\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/issuer/notifications").with(service()))
                .andExpect(status().isForbidden());
    }

    private ResultActions verify(UUID transactionId, String otp) throws Exception {
        return mvc.perform(post("/api/issuer/otp/verify").with(service())
                .header("X-Transaction-Id", transactionId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"" + transactionId + "\",\"otp\":\"" + otp + "\"}"));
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

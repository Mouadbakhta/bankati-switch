package com.cartati.issuer.contract;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.service;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.Contracts;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Test de contrat fournisseur de l'émetteur : chaque requête du switch et chaque réponse de C (décision, refus,
 * rejeu, conflit, OTP, boîte SMS, ProblemDetail) est validée contre {@code issuer.yaml} épinglé. Le switch
 * (équipe B) valide de son côté ses requêtes et ses stubs contre la même spec.
 */
@Disabled("Contrat absent du dépôt : issuer.yaml")
class IssuerContractTest extends PostgresIntegrationTest {

    private static final OpenApiInteractionValidator ISSUER = Contracts.validator("issuer.yaml");
    private static final Pattern OTP = Pattern.compile("\\b(\\d{6})\\b");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    /** Demande telle que le switch l'envoie : X-Transaction-Id et Idempotency-Key = transactionId. */
    private ResultActions authorize(UUID tx, String body) throws Exception {
        return mvc.perform(post("/api/issuer/authorizations").with(service())
                .header("X-Transaction-Id", tx.toString())
                .header("Idempotency-Key", tx.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void authorization_replay_conflict_and_lookup_follow_the_contract() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = UUID.randomUUID();
        String body = IssuerFixtures.authorizationBody(tx, card, 12_550, "POS");

        authorize(tx, body).andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        authorize(tx, body).andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        authorize(tx, IssuerFixtures.authorizationBody(tx, card, 99_999, "POS"))
                .andExpect(status().isConflict())
                .andExpect(openApi().isValid(ISSUER));

        mvc.perform(get("/api/issuer/authorizations/{id}", tx).with(service()))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(ISSUER));
        mvc.perform(get("/api/issuer/authorizations/{id}", UUID.randomUUID()).with(service()))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(ISSUER));
    }

    @Test
    void refusals_and_unknown_card_follow_the_contract() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(1_000);
        UUID tx = UUID.randomUUID();
        authorize(tx, IssuerFixtures.authorizationBody(tx, card, 5_000, "POS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refusalCode").value("SOLDE_INSUFFISANT"))
                .andExpect(openApi().isValid(ISSUER));

        UUID wrongCvv = UUID.randomUUID();
        String otherCvv = "000".equals(card.cvv()) ? "001" : "000";
        authorize(wrongCvv, IssuerFixtures.authorizationBody(wrongCvv, card.pan(), otherCvv, card.expiryMonth(),
                        card.expiryYear(), 500, "POS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"))
                .andExpect(openApi().isValid(ISSUER));

        UUID unknown = UUID.randomUUID();
        authorize(unknown, IssuerFixtures.authorizationBody(unknown, "4532109999999990", "123", 12, 2030, 500, "POS"))
                .andExpect(status().isNotFound())
                .andExpect(openApi().isValid(ISSUER));
    }

    @Test
    void otp_challenge_verification_and_sms_box_follow_the_contract() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = UUID.randomUUID();
        authorize(tx, IssuerFixtures.authorizationBody(tx, card, 4_200, "ECOMMERCE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"))
                .andExpect(openApi().isValid(ISSUER));

        mvc.perform(post("/api/issuer/otp/challenge").with(service()).header("X-Transaction-Id", tx.toString())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"transactionId\":\"" + tx + "\"}"))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(ISSUER));

        String sms = mvc.perform(get("/api/issuer/notifications").with(client(card.userId())))
                .andExpect(status().isOk())
                .andExpect(openApi().isValid(ISSUER))
                .andReturn().getResponse().getContentAsString();
        Matcher code = OTP.matcher(fixtures.json(sms).at("/content/0/message").asText());
        org.assertj.core.api.Assertions.assertThat(code.find()).as("OTP dans le dernier SMS").isTrue();
        String wrong = "000000".equals(code.group(1)) ? "111111" : "000000";

        verify(tx, wrong).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(openApi().isValid(ISSUER));
        verify(tx, code.group(1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(openApi().isValid(ISSUER));
    }

    @Test
    void reversals_follow_the_contract() throws Exception {
        UUID tx = UUID.randomUUID();
        authorize(tx, IssuerFixtures.authorizationBody(tx, fixtures.cardWithBalance(10_000), 1_000, "POS"))
                .andExpect(status().isOk());
        for (UUID id : new UUID[] {tx, tx, UUID.randomUUID()}) {
            mvc.perform(post("/api/issuer/reversals").with(service()).header("X-Transaction-Id", id.toString())
                            .header("Idempotency-Key", id.toString()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"transactionId\":\"" + id + "\",\"reason\":\"ISSUER_TIMEOUT\",\"amount\":1000,"
                                    + "\"requestedAt\":\"2026-12-12T10:00:00Z\"}"))
                    .andExpect(status().isOk())
                    .andExpect(openApi().isValid(ISSUER));
        }
    }

    @Test
    void captures_follow_the_contract() throws Exception {
        UUID tx = UUID.randomUUID();
        authorize(tx, IssuerFixtures.authorizationBody(tx, fixtures.cardWithBalance(10_000), 1_000, "POS"))
                .andExpect(status().isOk());
        fixtures.capture(tx, 2_000).andExpect(status().isUnprocessableEntity()).andExpect(openApi().isValid(ISSUER));
        fixtures.capture(tx, 800).andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        fixtures.capture(tx, 800).andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        fixtures.capture(tx, 900).andExpect(status().isConflict()).andExpect(openApi().isValid(ISSUER));
        fixtures.capture(UUID.randomUUID(), 800).andExpect(status().isNotFound()).andExpect(openApi().isValid(ISSUER));
    }

    @Test
    void refunds_follow_the_contract() throws Exception {
        UUID tx = fixtures.captured(fixtures.cardWithBalance(10_000), 1_000);
        UUID refundId = UUID.randomUUID();
        fixtures.refund(refundId, tx, 400).andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        fixtures.refund(refundId, tx, 400).andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        fixtures.refund(refundId, tx, 500).andExpect(status().isConflict()).andExpect(openApi().isValid(ISSUER));
        fixtures.refund(UUID.randomUUID(), tx, 700).andExpect(status().isUnprocessableEntity())
                .andExpect(openApi().isValid(ISSUER));
        fixtures.refund(UUID.randomUUID(), tx, 600).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMBOURSEE")).andExpect(openApi().isValid(ISSUER));
        fixtures.refund(UUID.randomUUID(), UUID.randomUUID(), 600).andExpect(status().isNotFound())
                .andExpect(openApi().isValid(ISSUER));
    }

    private ResultActions verify(UUID tx, String otp) throws Exception {
        return mvc.perform(post("/api/issuer/otp/verify").with(service()).header("X-Transaction-Id", tx.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"" + tx + "\",\"otp\":\"" + otp + "\"}"));
    }
}

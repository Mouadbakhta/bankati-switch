package com.cartati.issuer.web;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.testSecret;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.Contracts;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

/**
 * Ajout au portefeuille (CFL-85) : le token-service (simulé par WireMock) reçoit la référence de la carte,
 * jamais le PAN ; le porteur reçoit le token et le PAN masqué. Seul le propriétaire d'une carte active peut l'ajouter.
 */
@ExtendWith(OutputCaptureExtension.class)
class CardWalletIntegrationTest extends PostgresIntegrationTest {

    private static final WireMockServer TOKEN_SERVICE =
            new WireMockServer(WireMockConfiguration.options().dynamicPort());

    static {
        TOKEN_SERVICE.start();
    }

    @DynamicPropertySource
    static void tokenServiceUrl(DynamicPropertyRegistry registry) {
        registry.add("cartati.issuer.token-service.base-url", TOKEN_SERVICE::baseUrl);
    }

    private static final String CORRELATION_ID = "9d0c1b2a-3f4e-4d5c-8b6a-7f8e9d0c1b2a";
    private static final OpenApiInteractionValidator CONTRACT = Contracts.validator("issuer-service.yaml");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        TOKEN_SERVICE.resetAll();
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    private static void tokenServiceAnswers() {
        TOKEN_SERVICE.stubFor(post(urlEqualTo("/api/token/tokens")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"token\":\"tok_7c2e9a\",\"status\":\"ACTIVE\",\"createdAt\":\"2026-12-13T10:00:00Z\"}")));
    }

    private ResultActions addToWallet(UUID cardId, RequestPostProcessor caller) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post("/api/issuer/cards/{id}/wallet", cardId).with(caller)
                .header("X-Correlation-Id", CORRELATION_ID));
    }

    @Test
    void owner_adds_an_active_card_and_the_pan_never_leaves_the_issuer(CapturedOutput output) throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        tokenServiceAnswers();

        String body = addToWallet(card.cardId(), client(card.userId()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").value("tok_7c2e9a"))
                .andExpect(jsonPath("$.cardId").value(card.cardId().toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.maskedPan").value(card.pan().substring(0, 6) + "******" + card.pan().substring(12)))
                .andExpect(openApi().isValid(CONTRACT))
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> stored = jdbc.queryForMap("SELECT card_ref, cardholder_id FROM cards WHERE id = ?",
                card.cardId());
        TOKEN_SERVICE.verify(1, postRequestedFor(urlEqualTo("/api/token/tokens"))
                .withHeader("X-Client-Id", equalTo("ISSUER-SERVICE"))
                .withHeader("X-Client-Secret", equalTo(testSecret("cartati.security.issuer-client-secret")))
                .withHeader("X-Correlation-Id", equalTo(CORRELATION_ID))
                .withoutHeader("Authorization")
                .withRequestBody(equalToJson("{\"issuerId\":\"BANK_C\",\"cardRef\":\"" + stored.get("card_ref")
                        + "\",\"bin\":\"453210\",\"last4\":\"" + card.pan().substring(12) + "\",\"cardholderRef\":\""
                        + stored.get("cardholder_id") + "\"}")));
        assertThat(TOKEN_SERVICE.getAllServeEvents()).allSatisfy(event ->
                assertThat(event.getRequest().toString()).doesNotContain(card.pan()));
        assertThat(body).doesNotContain(card.pan());
        assertThat(output.getAll()).doesNotContain(card.pan());
    }

    @Test
    void another_client_or_the_back_office_cannot_add_the_card() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        tokenServiceAnswers();

        addToWallet(card.cardId(), client(UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CARTE_INCONNUE"));
        addToWallet(card.cardId(), agent()).andExpect(status().isForbidden());
        TOKEN_SERVICE.verify(0, postRequestedFor(urlEqualTo("/api/token/tokens")));
    }

    @Test
    void a_blocked_card_cannot_enter_the_wallet() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        mvc.perform(MockMvcRequestBuilders.post("/api/issuer/cards/{id}/block", card.cardId())
                        .with(client(card.userId())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"TEMPORARY\"}"))
                .andExpect(status().isOk());

        addToWallet(card.cardId(), client(card.userId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CARTE_INACTIVE"))
                .andExpect(openApi().isValid(CONTRACT));
        TOKEN_SERVICE.verify(0, postRequestedFor(urlEqualTo("/api/token/tokens")));
    }

    @Test
    void token_service_failure_is_a_clean_503() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        TOKEN_SERVICE.stubFor(post(urlEqualTo("/api/token/tokens")).willReturn(aResponse().withStatus(500)));

        addToWallet(card.cardId(), client(card.userId()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("TOKEN_SERVICE_INDISPONIBLE"))
                .andExpect(header().exists("Retry-After"))
                .andExpect(openApi().isValid(CONTRACT));
        // Pas de nouvel essai : le contrat ne dit pas cet appel idempotent
        TOKEN_SERVICE.verify(1, postRequestedFor(urlEqualTo("/api/token/tokens")));
    }
}

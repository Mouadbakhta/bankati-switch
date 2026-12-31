package com.cartati.issuer.web;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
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
 * Ajout au portefeuille (CFL-85) : l'émetteur confie le PAN au token-service (simulé par WireMock) et ne renvoie
 * au porteur que le token et le PAN masqué. Seul le propriétaire d'une carte active peut l'ajouter.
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

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        TOKEN_SERVICE.resetAll();
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    /** Lu à la demande : les tests sans contrat s'exécutent même si issuer.yaml est absent. */
    private static OpenApiInteractionValidator issuerContract() {
        return Contracts.validator("issuer.yaml");
    }

    private static void tokenServiceAnswers(IssuedCard card) {
        String masked = card.pan().substring(0, 6) + "******" + card.pan().substring(12);
        TOKEN_SERVICE.stubFor(post(urlEqualTo("/api/token/tokens")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"token\":\"9900001234567890\",\"cardId\":\"" + card.cardId() + "\",\"deviceId\":\"pixel-7\","
                        + "\"maskedPan\":\"" + masked + "\",\"status\":\"ACTIVE\",\"lastAtc\":0,"
                        + "\"createdAt\":\"2026-12-13T10:00:00Z\"}")));
    }

    private ResultActions addToWallet(UUID cardId, RequestPostProcessor caller) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post("/api/issuer/cards/{id}/wallet", cardId).with(caller)
                .contentType(MediaType.APPLICATION_JSON).content("{\"deviceId\":\"pixel-7\"}"));
    }

    @Test
    @Disabled("Contrat absent du dépôt : issuer.yaml")
    void owner_adds_an_active_card_and_only_the_token_service_sees_the_pan(CapturedOutput output) throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        tokenServiceAnswers(card);

        String body = addToWallet(card.cardId(), client(card.userId()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").value("9900001234567890"))
                .andExpect(jsonPath("$.cardId").value(card.cardId().toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.maskedPan").value(card.pan().substring(0, 6) + "******" + card.pan().substring(12)))
                .andExpect(openApi().isValid(issuerContract()))
                .andReturn().getResponse().getContentAsString();

        TOKEN_SERVICE.verify(1, postRequestedFor(urlEqualTo("/api/token/tokens"))
                .withRequestBody(matchingJsonPath("$.card.pan", equalTo(card.pan())))
                .withRequestBody(matchingJsonPath("$.cardId", equalTo(card.cardId().toString())))
                .withRequestBody(matchingJsonPath("$.userId", equalTo(card.userId().toString())))
                .withRequestBody(matchingJsonPath("$.deviceId", equalTo("pixel-7"))));
        assertThat(body).doesNotContain(card.pan());
        assertThat(output.getAll()).doesNotContain(card.pan());
    }

    @Test
    void another_client_or_the_back_office_cannot_add_the_card() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        tokenServiceAnswers(card);

        addToWallet(card.cardId(), client(UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CARTE_INCONNUE"));
        addToWallet(card.cardId(), agent()).andExpect(status().isForbidden());
        TOKEN_SERVICE.verify(0, postRequestedFor(urlEqualTo("/api/token/tokens")));
    }

    @Test
    @Disabled("Contrat absent du dépôt : issuer.yaml")
    void a_blocked_card_cannot_enter_the_wallet() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        mvc.perform(MockMvcRequestBuilders.post("/api/issuer/cards/{id}/block", card.cardId())
                        .with(client(card.userId())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"TEMPORARY\"}"))
                .andExpect(status().isOk());

        addToWallet(card.cardId(), client(card.userId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CARTE_INACTIVE"))
                .andExpect(openApi().isValid(issuerContract()));
        TOKEN_SERVICE.verify(0, postRequestedFor(urlEqualTo("/api/token/tokens")));
    }

    @Test
    @Disabled("Contrat absent du dépôt : issuer.yaml")
    void token_service_failure_is_a_clean_503() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);
        TOKEN_SERVICE.stubFor(post(urlEqualTo("/api/token/tokens")).willReturn(aResponse().withStatus(500)));

        addToWallet(card.cardId(), client(card.userId()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("TOKEN_SERVICE_INDISPONIBLE"))
                .andExpect(openApi().isValid(issuerContract()));
    }
}

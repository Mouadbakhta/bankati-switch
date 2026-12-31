package com.cartati.issuer.web;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static com.cartati.issuer.support.TestJwt.agent;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.Contracts;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/** PAN complet après ré-authentification (CFL-86) : propriétaire seulement, jeton de moins de 120 s, jamais logué. */
@ExtendWith(OutputCaptureExtension.class)
class CardRevealIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    /** Lu à la demande : les tests sans contrat s'exécutent même si issuer.yaml est absent. */
    private static OpenApiInteractionValidator issuerContract() {
        return Contracts.validator("issuer.yaml");
    }

    /** JWT CLIENT émis à {@code issuedAt} (null : sans claim iat). */
    private static RequestPostProcessor clientIssuedAt(UUID userId, Instant issuedAt) {
        return jwt().jwt(j -> {
            j.subject(userId.toString());
            if (issuedAt != null) {
                j.issuedAt(issuedAt);
            }
        }).authorities(new SimpleGrantedAuthority("ROLE_CLIENT"));
    }

    @Test
    @Disabled("Contrat absent du dépôt : issuer.yaml")
    void owner_with_a_fresh_token_sees_the_full_pan_never_cached_never_logged(CapturedOutput output) throws Exception {
        IssuedCard card = fixtures.cardWithBalance(0);

        mvc.perform(post("/api/issuer/cards/{id}/reveal", card.cardId())
                        .with(clientIssuedAt(card.userId(), Instant.now().minusSeconds(10))))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.pan").value(card.pan()))
                .andExpect(jsonPath("$.expiryMonth").value(card.expiryMonth()))
                .andExpect(jsonPath("$.expiryYear").value(card.expiryYear()))
                .andExpect(jsonPath("$.cvv").doesNotExist())
                .andExpect(openApi().isValid(issuerContract()));

        assertThat(output.getAll()).doesNotContain(card.pan())
                .contains("PAN de la carte " + card.cardId());
    }

    @Test
    @Disabled("Contrat absent du dépôt : issuer.yaml")
    void an_old_or_undated_token_requires_reauthentication() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(0);

        mvc.perform(post("/api/issuer/cards/{id}/reveal", card.cardId())
                        .with(clientIssuedAt(card.userId(), Instant.now().minusSeconds(121))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REAUTHENTIFICATION_REQUISE"))
                .andExpect(jsonPath("$.pan").doesNotExist())
                .andExpect(openApi().isValid(issuerContract()));
        mvc.perform(post("/api/issuer/cards/{id}/reveal", card.cardId()).with(clientIssuedAt(card.userId(), null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REAUTHENTIFICATION_REQUISE"));
    }

    @Test
    void another_client_or_the_back_office_never_sees_the_pan() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(0);

        mvc.perform(post("/api/issuer/cards/{id}/reveal", card.cardId())
                        .with(clientIssuedAt(UUID.randomUUID(), Instant.now())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CARTE_INCONNUE"));
        mvc.perform(post("/api/issuer/cards/{id}/reveal", card.cardId()).with(agent()))
                .andExpect(status().isForbidden());
    }
}

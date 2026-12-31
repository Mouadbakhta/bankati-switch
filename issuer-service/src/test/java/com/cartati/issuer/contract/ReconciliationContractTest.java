package com.cartati.issuer.contract;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.model.SimpleResponse;
import com.cartati.issuer.SwitchStubIntegrationTest;
import com.cartati.issuer.support.ClearingFiles;
import com.cartati.issuer.support.Contracts;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.http.HttpHeader;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;

/**
 * Contrat de la réconciliation, dans les deux sens :
 * <ul>
 *   <li>fournisseur : requêtes et réponses de {@code /api/issuer/reconciliations} validées contre issuer.yaml ;</li>
 *   <li>consommateur : chaque requête envoyée au switch (simulé), et chaque réponse simulée, validée contre
 *       switch.yaml : le switch de l'équipe B répond exactement ce que l'émetteur sait lire.</li>
 * </ul>
 */
@Disabled("Contrat absent du dépôt : issuer.yaml et switch.yaml")
class ReconciliationContractTest extends SwitchStubIntegrationTest {

    private static final OpenApiInteractionValidator ISSUER_SPEC = Contracts.validator("issuer.yaml");
    private static final OpenApiInteractionValidator SWITCH_SPEC = Contracts.validator("switch.yaml");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void exchanges_with_the_switch_follow_its_contract() {
        for (ServeEvent event : SWITCH.getAllServeEvents()) {
            URI uri = URI.create(event.getRequest().getUrl());
            SimpleRequest.Builder request = new SimpleRequest.Builder(event.getRequest().getMethod().getName(),
                    uri.getPath());
            for (HttpHeader header : event.getRequest().getHeaders().all()) {
                request.withHeader(header.key(), header.values());
            }
            Request sent = request.build();
            Contracts.assertValid("requête de l'émetteur vers le switch " + uri,
                    SWITCH_SPEC.validateRequest(sent));
            SimpleResponse.Builder response = SimpleResponse.Builder.status(event.getResponse().getStatus());
            for (HttpHeader header : event.getResponse().getHeaders().all()) {
                response.withHeader(header.key(), header.values());
            }
            response.withBody(event.getResponse().getBodyAsString());
            Contracts.assertValid("réponse simulée du switch " + uri,
                    SWITCH_SPEC.validateResponse(uri.getPath(), com.atlassian.oai.validator.model.Request.Method.GET,
                            response.build()));
        }
    }

    private ResultActions reconcile(UUID fileId) throws Exception {
        return mvc.perform(post("/api/issuer/reconciliations").with(agent())
                .contentType(MediaType.APPLICATION_JSON).content("{\"fileId\":\"" + fileId + "\"}"));
    }

    @Test
    void reconciliations_follow_the_contract() throws Exception {
        ClearingFiles file = ClearingFiles.day("BANK_C", LocalDate.parse("2025-06-01"));
        file.capture(UUID.randomUUID(), 1500, file.noon()).servedBy(SWITCH);

        String created = reconcile(file.fileId()).andExpect(status().isCreated())
                .andExpect(openApi().isValid(ISSUER_SPEC)).andReturn().getResponse().getContentAsString();
        reconcile(file.fileId()).andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER_SPEC));
        String id = objectMapper.readTree(created).get("reconciliationId").asText();
        mvc.perform(get("/api/issuer/reconciliations/" + id).with(agent()))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER_SPEC));
        mvc.perform(get("/api/issuer/reconciliations").param("businessDate", "2025-06-01").with(agent()))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER_SPEC));
    }

    @Test
    void reconciliation_errors_follow_the_contract() throws Exception {
        ClearingFiles altered = ClearingFiles.day("BANK_C", LocalDate.parse("2025-06-02"));
        altered.capture(UUID.randomUUID(), 1500, altered.noon());
        altered.servedBy(SWITCH, altered.content().replace(";1500;", ";1600;"));
        reconcile(altered.fileId()).andExpect(status().isCreated()).andExpect(openApi().isValid(ISSUER_SPEC));

        ClearingFiles foreign = ClearingFiles.day("BANK_X", LocalDate.parse("2025-06-02")).servedBy(SWITCH);
        reconcile(foreign.fileId()).andExpect(status().isUnprocessableEntity()).andExpect(openApi().isValid(ISSUER_SPEC));

        mvc.perform(get("/api/issuer/reconciliations/" + UUID.randomUUID()).with(agent()))
                .andExpect(status().isNotFound()).andExpect(openApi().isValid(ISSUER_SPEC));
        mvc.perform(get("/api/issuer/reconciliations").with(client(UUID.randomUUID())))
                .andExpect(status().isForbidden()).andExpect(openApi().isValid(ISSUER_SPEC));
    }
}

package com.cartati.issuer.web;

import static com.cartati.issuer.support.IssuerFixtures.authorizationBody;
import static com.cartati.issuer.support.TestJwt.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Traçage distribué (L16) : l'émetteur continue la trace du switch (traceparent W3C) ; ses logs portent le
 * traceId et le transactionId, en clair (ni l'un ni l'autre n'est pris pour un PAN par le masquage).
 */
@AutoConfigureObservability(metrics = false)
@ExtendWith(OutputCaptureExtension.class)
class AuthorizationTracingIntegrationTest extends PostgresIntegrationTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void decision_is_logged_inside_the_switch_trace(CapturedOutput output) throws Exception {
        IssuedCard card = new IssuerFixtures(mvc, objectMapper).cardWithBalance(100_000);
        UUID id = UUID.randomUUID();

        mvc.perform(post("/api/issuer/authorizations").with(service())
                        .header("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01")
                        .header("baggage", "transactionId=" + id)
                        .header("X-Transaction-Id", id.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(authorizationBody(id, card, 2_500, "POS")))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));

        assertThat(output.getOut().lines()
                .filter(line -> line.contains("Autorisation " + id))
                .toList())
                .isNotEmpty()
                .allSatisfy(line -> assertThat(line).contains("tx=" + id).contains("trace=" + TRACE_ID));
    }
}

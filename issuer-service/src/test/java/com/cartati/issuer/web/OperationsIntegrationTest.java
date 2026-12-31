package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Écran « Opérations » de l'app porteur (CFL-84) : commerçant, statut, montants, cloisonnement par porteur. */
class OperationsIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    @Test
    void client_sees_its_operations_most_recent_first_with_merchant_status_and_amounts() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(50_000);
        UUID captured = fixtures.captured(card, 12_000);
        UUID refused = UUID.randomUUID();
        fixtures.authorize(refused, card, 900_000, "POS").andExpect(jsonPath("$.status").value("REFUSEE"));
        UUID refundId = UUID.randomUUID();
        fixtures.refund(refundId, captured, 2_000);

        mvc.perform(get("/api/issuer/accounts/{id}/operations", card.accountId()).with(client(card.userId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].transactionId").value(refused.toString()))
                .andExpect(jsonPath("$.content[0].status").value("REFUSEE"))
                .andExpect(jsonPath("$.content[0].declineCode").isNotEmpty())
                .andExpect(jsonPath("$.content[1].transactionId").value(captured.toString()))
                .andExpect(jsonPath("$.content[1].type").value("PAYMENT"))
                .andExpect(jsonPath("$.content[1].amount").value(12_000))
                .andExpect(jsonPath("$.content[1].capturedAmount").value(12_000))
                .andExpect(jsonPath("$.content[1].refundedAmount").value(2_000))
                .andExpect(jsonPath("$.content[1].merchantId").value("M-0001"))
                .andExpect(jsonPath("$.content[1].maskedPan").value(org.hamcrest.Matchers.containsString("******")))
                .andExpect(jsonPath("$.content[1].cardId").value(card.cardId().toString()));

        mvc.perform(get("/api/issuer/accounts/{id}/operations", card.accountId()).param("size", "1")
                        .with(client(card.userId())))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.totalPages").value(2));
    }

    @Test
    void another_client_never_sees_the_operations_but_the_back_office_does() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(50_000);
        fixtures.authorize(UUID.randomUUID(), card, 1_000, "POS");

        mvc.perform(get("/api/issuer/accounts/{id}/operations", card.accountId()).with(client(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMPTE_INCONNU"));
        mvc.perform(get("/api/issuer/accounts/{id}/operations", card.accountId()).with(agent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }
}

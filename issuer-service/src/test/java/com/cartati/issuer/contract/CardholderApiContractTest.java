package com.cartati.issuer.contract;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.Contracts;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.Holder;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * API porteur et back-office (contrats v1.6.0, CFL-84) : chaque requête et réponse validée contre issuer.yaml,
 * c'est la garantie que les clients générés du front (app porteur) correspondent au service.
 */
@Disabled("Contrat absent du dépôt : issuer.yaml")
class CardholderApiContractTest extends PostgresIntegrationTest {

    private static final OpenApiInteractionValidator ISSUER = Contracts.validator("issuer.yaml");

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
    void cardholder_account_ledger_and_operations_follow_the_contract() throws Exception {
        UUID userId = UUID.randomUUID();
        mvc.perform(post("/api/issuer/cardholders").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"firstName\":\"Nora\",\"lastName\":\"Idrissi\"}"))
                .andExpect(status().isCreated()).andExpect(openApi().isValid(ISSUER));
        IssuedCard card = fixtures.cardWithBalance(80_000);
        fixtures.captured(card, 1_500);

        mvc.perform(get("/api/issuer/cardholders/me").with(client(card.userId())))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(get("/api/issuer/accounts/{id}", card.accountId()).with(client(card.userId())))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(get("/api/issuer/accounts/{id}/ledger", card.accountId()).with(client(card.userId())))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(get("/api/issuer/accounts/{id}/operations", card.accountId()).with(client(card.userId())))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(get("/api/issuer/accounts/{id}/cards", card.accountId()).with(client(card.userId())))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(get("/api/issuer/accounts/{id}", UUID.randomUUID()).with(client(card.userId())))
                .andExpect(status().isNotFound()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(post("/api/issuer/accounts/{id}/deposits", card.accountId()).with(agent())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositId\":\"" + UUID.randomUUID() + "\",\"amount\":500}"))
                .andExpect(status().isCreated()).andExpect(openApi().isValid(ISSUER));
    }

    @Test
    void card_management_follows_the_contract() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(10_000);

        mvc.perform(get("/api/issuer/cards/{id}", card.cardId()).with(client(card.userId())))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(put("/api/issuer/cards/{id}/limits", card.cardId()).with(client(card.userId()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"dailyLimit\":100000,\"monthlyLimit\":500000}"))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(post("/api/issuer/cards/{id}/block", card.cardId()).with(client(card.userId()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"TEMPORARY\"}"))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(post("/api/issuer/cards/{id}/unblock", card.cardId()).with(client(card.userId())))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
    }

    @Test
    void prepaid_and_virtual_cards_follow_the_contract() throws Exception {
        Holder holder = fixtures.holder(50_000);
        mvc.perform(post("/api/issuer/cards/prepaid").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardholderId\":\"" + holder.cardholderId() + "\"}"))
                .andExpect(status().isCreated()).andExpect(openApi().isValid(ISSUER));
        IssuedCard prepaid = fixtures.prepaid(holder, null);
        fixtures.topUp(prepaid.cardId(), UUID.randomUUID(), 2_000, holder.currentAccountId(), client(holder.userId()))
                .andExpect(status().isCreated()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(put("/api/issuer/accounts/{id}/kyc", prepaid.accountId()).with(agent())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"kycLevel\":\"VERIFIED\"}"))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));
        mvc.perform(post("/api/issuer/cards/{id}/close", prepaid.cardId()).with(client(holder.userId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refundAccountId\":\"" + holder.currentAccountId() + "\"}"))
                .andExpect(status().isOk()).andExpect(openApi().isValid(ISSUER));

        mvc.perform(post("/api/issuer/cards/virtual").with(client(holder.userId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fundingAccountId\":\"" + holder.currentAccountId()
                                + "\",\"maxAmount\":5000,\"usage\":\"DURATION\",\"validityMinutes\":30}"))
                .andExpect(status().isCreated()).andExpect(openApi().isValid(ISSUER));
    }
}

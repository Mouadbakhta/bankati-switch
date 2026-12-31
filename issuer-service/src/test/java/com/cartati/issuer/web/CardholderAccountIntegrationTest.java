package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Porteurs, comptes et versements à travers l'API, sur PostgreSQL. */
class CardholderAccountIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void agent_opens_a_cardholder_with_an_empty_account_and_the_client_sees_it() throws Exception {
        UUID userId = UUID.randomUUID();
        JsonNode created = createCardholder(userId);
        assertThat(created.at("/accounts/0/available").asLong()).isZero();
        assertThat(created.at("/accounts/0/currency").asText()).isEqualTo("MAD");

        mvc.perform(get("/api/issuer/cardholders/me").with(client(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(created.get("id").asText()));
        mvc.perform(get("/api/issuer/cardholders/" + created.get("id").asText()).with(agent()))
                .andExpect(status().isOk());
    }

    @Test
    void the_same_user_cannot_be_opened_twice() throws Exception {
        UUID userId = UUID.randomUUID();
        createCardholder(userId);
        mvc.perform(post("/api/issuer/cardholders").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content(cardholderJson(userId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PORTEUR_EXISTANT"));
    }

    @Test
    void a_client_cannot_open_a_cardholder_nor_deposit() throws Exception {
        mvc.perform(post("/api/issuer/cardholders").with(client(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content(cardholderJson(UUID.randomUUID())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"));
    }

    @Test
    void invalid_cardholder_is_a_validation_error() throws Exception {
        mvc.perform(post("/api/issuer/cardholders").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + UUID.randomUUID() + "\",\"firstName\":\"\",\"lastName\":\"X\","
                                + "\"phoneNumber\":\"123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors.firstName").exists())
                .andExpect(jsonPath("$.errors.phoneNumber").exists());
    }

    @Test
    void deposit_is_idempotent_and_appears_in_balance_and_ledger() throws Exception {
        UUID userId = UUID.randomUUID();
        String accountId = createCardholder(userId).at("/accounts/0/id").asText();
        UUID depositId = UUID.randomUUID();
        String body = "{\"depositId\":\"" + depositId + "\",\"amount\":150000}";

        String first = mvc.perform(post("/api/issuer/accounts/" + accountId + "/deposits").with(agent())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.amount").value(150000))
                .andReturn().getResponse().getContentAsString();
        String replay = mvc.perform(post("/api/issuer/accounts/" + accountId + "/deposits").with(agent())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(replay)).isEqualTo(objectMapper.readTree(first));

        mvc.perform(get("/api/issuer/accounts/" + accountId).with(client(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(150000))
                .andExpect(jsonPath("$.held").value(0));
        mvc.perform(get("/api/issuer/accounts/" + accountId + "/ledger").with(client(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].type").value("DEPOSIT"))
                .andExpect(jsonPath("$.content[0].amount").value(150000));
    }

    @Test
    void same_deposit_key_with_another_amount_is_refused() throws Exception {
        String accountId = createCardholder(UUID.randomUUID()).at("/accounts/0/id").asText();
        UUID depositId = UUID.randomUUID();
        deposit(accountId, "{\"depositId\":\"" + depositId + "\",\"amount\":1000}").andExpect(status().isCreated());

        deposit(accountId, "{\"depositId\":\"" + depositId + "\",\"amount\":2000}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void decimal_amount_is_refused() throws Exception {
        String accountId = createCardholder(UUID.randomUUID()).at("/accounts/0/id").asText();
        deposit(accountId, "{\"depositId\":\"" + UUID.randomUUID() + "\",\"amount\":12.5}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.field").value("amount"));
        deposit(accountId, "{\"depositId\":\"" + UUID.randomUUID() + "\",\"amount\":0}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void a_client_does_not_see_another_cardholder_account() throws Exception {
        String accountId = createCardholder(UUID.randomUUID()).at("/accounts/0/id").asText();
        mvc.perform(get("/api/issuer/accounts/" + accountId).with(client(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMPTE_INCONNU"));
        mvc.perform(get("/api/issuer/cardholders/me").with(client(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PORTEUR_INCONNU"));
    }

    @Test
    void deposit_on_unknown_account_is_a_404() throws Exception {
        deposit(UUID.randomUUID().toString(), "{\"depositId\":\"" + UUID.randomUUID() + "\",\"amount\":100}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMPTE_INCONNU"));
    }

    private org.springframework.test.web.servlet.ResultActions deposit(String accountId, String body) throws Exception {
        return mvc.perform(post("/api/issuer/accounts/" + accountId + "/deposits").with(agent())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private JsonNode createCardholder(UUID userId) throws Exception {
        String json = mvc.perform(post("/api/issuer/cardholders").with(agent())
                        .contentType(MediaType.APPLICATION_JSON).content(cardholderJson(userId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json);
    }

    private static String cardholderJson(UUID userId) {
        return "{\"userId\":\"" + userId + "\",\"firstName\":\"Sara\",\"lastName\":\"Alaoui\","
                + "\"phoneNumber\":\"0612345678\"}";
    }
}

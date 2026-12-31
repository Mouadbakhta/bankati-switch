package com.cartati.issuer.service;

import static com.cartati.issuer.support.TestJwt.client;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.Channel;
import com.cartati.issuer.dto.CardData;
import com.cartati.issuer.dto.IssuerAuthorizationRequest;
import com.cartati.issuer.dto.IssuerAuthorizationResponse;
import com.cartati.issuer.dto.MerchantData;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.Holder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Une virtuelle à usage unique attaquée par 12 autorisations simultanées (PostgreSQL réel, CountDownLatch) : le
 * verrou de la carte sérialise les décisions et la consommation (USED) est validée avec la provision, donc une
 * seule autorisation est accordée.
 */
class VirtualCardConcurrencyIntegrationTest extends PostgresIntegrationTest {

    private static final int THREADS = 12;

    @Autowired
    private AuthorizationService authorizationService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void a_single_use_card_is_authorized_only_once_under_concurrency() throws Exception {
        IssuerFixtures fixtures = new IssuerFixtures(mvc, objectMapper);
        Holder holder = fixtures.holder(100_000);
        JsonNode issued = objectMapper.readTree(mvc.perform(post("/api/issuer/cards/virtual")
                        .with(client(holder.userId())).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fundingAccountId\":\"" + holder.currentAccountId()
                                + "\",\"maxAmount\":50000,\"usage\":\"SINGLE_USE\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        CardData card = new CardData(issued.get("pan").asText(), issued.at("/card/expiryMonth").asInt(),
                issued.at("/card/expiryYear").asInt(), issued.get("cvv").asText());

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<IssuerAuthorizationResponse> responses = new ArrayList<>();
        try {
            List<Future<IssuerAuthorizationResponse>> futures = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return objectMapper.readValue(authorizationService.authorize(new IssuerAuthorizationRequest(
                            UUID.randomUUID(), Channel.POS, 3_000L, "MAD", new MerchantData("M-CONC", "MA", "5411"),
                            card, null, null, Instant.now())).body(), IssuerAuthorizationResponse.class);
                }));
            }
            start.countDown();
            for (Future<IssuerAuthorizationResponse> future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(responses).filteredOn(r -> r.status() == TransactionStatus.AUTORISEE).hasSize(1);
        assertThat(responses).filteredOn(r -> r.declineCode() == RefusalCode.CARTE_EXPIREE).hasSize(THREADS - 1);
        var account = jdbc.queryForMap("SELECT available, held FROM accounts WHERE id = ?", holder.currentAccountId());
        assertThat(account.get("available")).isEqualTo(97_000L);
        assertThat(account.get("held")).isEqualTo(3_000L);
        assertThat(jdbc.queryForObject("SELECT status FROM cards WHERE id = ?::uuid", String.class,
                issued.at("/card/id").asText())).isEqualTo("USED");
    }
}

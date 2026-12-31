package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.Holder;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Carte virtuelle temporaire à travers l'API, sur PostgreSQL : usage unique ou durée, montant maximum,
 * commerçant unique, compte de financement, et les deux problèmes métiers de l'expiration.
 */
class VirtualCardIntegrationTest extends PostgresIntegrationTest {

    private static final Pattern OTP_IN_SMS = Pattern.compile("code de paiement est (\\d{6})");
    /** Commerçant des demandes d'autorisation de IssuerFixtures. */
    private static final String FIXTURE_MERCHANT = "M-0001";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    @Test
    void a_client_creates_a_virtual_card_funded_by_their_current_account() throws Exception {
        Holder holder = fixtures.holder(50_000);

        JsonNode issued = json(createVirtual(holder, holder.currentAccountId(), 20_000, "DURATION", 120, null)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString());

        assertThat(issued.get("pan").asText()).startsWith("453210").hasSize(16);
        assertThat(issued.at("/card/type").asText()).isEqualTo("VIRTUAL");
        assertThat(issued.at("/card/accountId").asText()).isEqualTo(holder.currentAccountId().toString());
        assertThat(issued.at("/card/virtualUsage").asText()).isEqualTo("DURATION");
        assertThat(issued.at("/card/maxAmount").asLong()).isEqualTo(20_000);
        assertThat(Instant.parse(issued.at("/card/validUntil").asText()))
                .isCloseTo(Instant.now().plus(2, ChronoUnit.HOURS), within(1, ChronoUnit.MINUTES));
        assertThat(issued.at("/card/allowedMerchantId").isMissingNode()).isTrue();
    }

    @Test
    void creation_is_bounded_and_only_on_an_own_open_current_account() throws Exception {
        Holder holder = fixtures.holder(0);
        Holder other = fixtures.holder(0);

        createVirtual(holder, holder.currentAccountId(), 20_000, "DURATION", 25 * 60, null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CARTE_VIRTUELLE_INVALIDE"));
        createVirtual(holder, holder.currentAccountId(), 500_001, "SINGLE_USE", null, null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("CARTE_VIRTUELLE_INVALIDE"));
        createVirtual(holder, holder.currentAccountId(), 20_000, "DURATION", 0, null)
                .andExpect(status().isBadRequest());
        createVirtual(holder, other.currentAccountId(), 20_000, "DURATION", null, null)
                .andExpect(status().isNotFound());
        IssuedCard prepaid = fixtures.prepaid(holder, null);
        createVirtual(holder, prepaid.accountId(), 20_000, "DURATION", null, null)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPTE_INVALIDE"));
    }

    @Test
    void a_single_use_card_pays_once_and_a_refusal_does_not_consume_it() throws Exception {
        Holder holder = fixtures.holder(10_000);
        IssuedCard card = virtual(holder, 20_000, "SINGLE_USE", null);

        // Refus (solde du compte de financement insuffisant) : la carte reste utilisable
        fixtures.authorize(UUID.randomUUID(), card, 15_000, "POS")
                .andExpect(jsonPath("$.refusalCode").value("SOLDE_INSUFFISANT"));
        fixtures.authorize(UUID.randomUUID(), card, 4_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));
        cardStatus(card, "USED");

        fixtures.authorize(UUID.randomUUID(), card, 1_000, "POS")
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("CARTE_EXPIREE"));
        // La provision est sur le compte de financement
        assertAccount(holder.currentAccountId(), 6_000, 4_000);
    }

    @Test
    void a_duration_card_is_capped_by_its_maximum_over_its_whole_life() throws Exception {
        Holder holder = fixtures.holder(100_000);
        IssuedCard card = virtual(holder, 10_000, "DURATION", null);

        fixtures.authorize(UUID.randomUUID(), card, 6_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));
        fixtures.authorize(UUID.randomUUID(), card, 5_000, "POS")
                .andExpect(jsonPath("$.refusalCode").value("PLAFOND_DEPASSE"));
        fixtures.authorize(UUID.randomUUID(), card, 4_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));
        fixtures.authorize(UUID.randomUUID(), card, 1, "POS")
                .andExpect(jsonPath("$.refusalCode").value("PLAFOND_DEPASSE"));
        cardStatus(card, "ACTIVE");
        assertAccount(holder.currentAccountId(), 90_000, 10_000);
    }

    @Test
    void a_single_merchant_card_is_refused_elsewhere() throws Exception {
        Holder holder = fixtures.holder(100_000);
        IssuedCard lockedElsewhere = virtual(holder, 10_000, "DURATION", "M-AUTRE");
        IssuedCard lockedHere = virtual(holder, 10_000, "DURATION", FIXTURE_MERCHANT);

        fixtures.authorize(UUID.randomUUID(), lockedElsewhere, 1_000, "POS")
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"));
        fixtures.authorize(UUID.randomUUID(), lockedHere, 1_000, "POS")
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        // En ligne aussi, avant même d'envoyer un OTP
        fixtures.authorize(UUID.randomUUID(), lockedElsewhere, 1_000, "ECOMMERCE")
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"));
    }

    /** Problème métier : « une carte virtuelle expire pendant une autorisation en cours ». */
    @Test
    void a_virtual_card_expiring_between_otp_and_its_entry_is_refused_at_the_decision() throws Exception {
        Holder holder = fixtures.holder(50_000);
        IssuedCard card = virtual(holder, 20_000, "DURATION", null);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 3_000, "ECOMMERCE")
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.pendingReason").value("OTP_REQUIRED"));

        // La fin de validité passe pendant que le porteur lit son SMS
        expireNow(card);
        verifyOtp(transactionId, latestOtp(holder))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.refusalCode").value("CARTE_EXPIREE"));

        // L'expiration est relue dans la transaction qui aurait posé la provision : aucun débit
        assertAccount(holder.currentAccountId(), 50_000, 0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ledger_entries WHERE operation_id = ?", Long.class,
                transactionId)).isZero();
    }

    /**
     * Problèmes métiers : une autorisation accordée avant l'expiration reste valable (sa provision n'est pas
     * perdue), et l'argent qui revient après l'expiration va sur le compte de financement.
     */
    @Test
    void an_authorization_granted_before_expiry_survives_it_and_its_money_returns_to_the_funding_account()
            throws Exception {
        Holder holder = fixtures.holder(50_000);
        IssuedCard card = virtual(holder, 20_000, "DURATION", null);
        UUID granted = UUID.randomUUID();
        fixtures.authorize(granted, card, 8_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        expireNow(card);
        fixtures.authorize(UUID.randomUUID(), card, 1_000, "POS")
                .andExpect(jsonPath("$.refusalCode").value("CARTE_EXPIREE"));
        assertAccount(holder.currentAccountId(), 42_000, 8_000);

        mvc.perform(post("/api/issuer/reversals").with(service()).header("X-Transaction-Id", granted.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + granted + "\",\"reason\":\"MERCHANT_CANCEL\",\"amount\":8000,"
                                + "\"requestedAt\":\"" + Instant.now() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("RELEASED"));
        assertAccount(holder.currentAccountId(), 50_000, 0);
    }

    @Test
    void a_revoked_virtual_card_is_refused_and_nothing_is_refunded() throws Exception {
        Holder holder = fixtures.holder(50_000);
        IssuedCard card = virtual(holder, 20_000, "DURATION", null);
        fixtures.authorize(UUID.randomUUID(), card, 2_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        mvc.perform(post("/api/issuer/cards/" + card.cardId() + "/close").with(client(holder.userId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.card.status").value("CLOSED"))
                .andExpect(jsonPath("$.refundedAmount").value(0));

        fixtures.authorize(UUID.randomUUID(), card, 1_000, "POS")
                .andExpect(jsonPath("$.refusalCode").value("CARTE_BLOQUEE"));
        // L'autorisation accordée avant la révocation garde sa provision sur le compte de financement
        assertAccount(holder.currentAccountId(), 48_000, 2_000);
    }

    private IssuedCard virtual(Holder holder, long maxAmount, String usage, String merchantId) throws Exception {
        JsonNode issued = json(createVirtual(holder, holder.currentAccountId(), maxAmount, usage, null, merchantId)
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());
        return new IssuedCard(UUID.fromString(issued.at("/card/id").asText()), holder.currentAccountId(),
                holder.userId(), issued.get("pan").asText(), issued.get("cvv").asText(),
                issued.at("/card/expiryMonth").asInt(), issued.at("/card/expiryYear").asInt());
    }

    private ResultActions createVirtual(Holder holder, UUID fundingAccountId, long maxAmount, String usage,
                                        Integer validityMinutes, String merchantId) throws Exception {
        String validity = validityMinutes == null ? "" : ",\"validityMinutes\":" + validityMinutes;
        String merchant = merchantId == null ? "" : ",\"merchantId\":\"" + merchantId + "\"";
        return mvc.perform(post("/api/issuer/cards/virtual").with(client(holder.userId()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fundingAccountId\":\"" + fundingAccountId + "\",\"maxAmount\":" + maxAmount
                        + ",\"usage\":\"" + usage + "\"" + validity + merchant + "}"));
    }

    /** Fin de validité atteinte maintenant (le mois imprimé ne change pas : seule l'heure compte). */
    private void expireNow(IssuedCard card) {
        jdbc.update("UPDATE cards SET valid_until = now() - interval '1 second' WHERE id = ?", card.cardId());
    }

    private ResultActions verifyOtp(UUID transactionId, String otp) throws Exception {
        return mvc.perform(post("/api/issuer/otp/verify").with(service())
                .header("X-Transaction-Id", transactionId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"" + transactionId + "\",\"otp\":\"" + otp + "\"}"));
    }

    private String latestOtp(Holder holder) throws Exception {
        String body = mvc.perform(get("/api/issuer/notifications").with(client(holder.userId())))
                .andReturn().getResponse().getContentAsString();
        Matcher matcher = OTP_IN_SMS.matcher(json(body).at("/content/0/message").asText());
        assertThat(matcher.find()).as("SMS d'OTP").isTrue();
        return matcher.group(1);
    }

    private void cardStatus(IssuedCard card, String expected) throws Exception {
        mvc.perform(get("/api/issuer/cards/" + card.cardId()).with(agent()))
                .andExpect(jsonPath("$.status").value(expected));
    }

    private void assertAccount(UUID accountId, long available, long held) {
        var row = jdbc.queryForMap("SELECT available, held FROM accounts WHERE id = ?", accountId);
        assertThat(row.get("available")).isEqualTo(available);
        assertThat(row.get("held")).isEqualTo(held);
    }

    private JsonNode json(String body) throws Exception {
        return objectMapper.readTree(body);
    }
}

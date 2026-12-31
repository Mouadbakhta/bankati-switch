package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.Holder;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Carte prépayée à travers l'API, sur PostgreSQL : recharge, plafond KYC, pas de découvert, clôture. */
class PrepaidCardIntegrationTest extends PostgresIntegrationTest {

    /** Plafonds par défaut (application.yml) : BASIC 2 000 MAD, VERIFIED 10 000 MAD. */
    private static final long BASIC_CEILING = 200_000;
    private static final long VERIFIED_CEILING = 1_000_000;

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
    void issuing_a_prepaid_opens_an_empty_prepaid_account_with_the_kyc_ceiling() throws Exception {
        Holder holder = fixtures.holder(0);
        IssuedCard card = fixtures.prepaid(holder, null);

        assertThat(card.accountId()).isNotEqualTo(holder.currentAccountId());
        assertThat(card.pan()).startsWith("453211");
        mvc.perform(get("/api/issuer/cards/" + card.cardId()).with(client(holder.userId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("PREPAID"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(get("/api/issuer/accounts/" + card.accountId()).with(client(holder.userId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("PREPAID"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.available").value(0))
                .andExpect(jsonPath("$.kycLevel").value("BASIC"))
                .andExpect(jsonPath("$.maxBalance").value(BASIC_CEILING));
        // Le compte prépayé apparaît parmi les comptes du porteur
        mvc.perform(get("/api/issuer/cardholders/me").with(client(holder.userId())))
                .andExpect(jsonPath("$.accounts.length()").value(2))
                .andExpect(jsonPath("$.accounts[0].type").value("CURRENT"));
    }

    @Test
    void a_cash_topup_is_credited_once_and_replayed_with_the_same_response() throws Exception {
        IssuedCard card = fixtures.prepaid(fixtures.holder(0), null);
        UUID topupId = UUID.randomUUID();

        String first = fixtures.topUp(card.cardId(), topupId, 50_000, null, agent())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(50_000))
                .andExpect(jsonPath("$.sourceAccountId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String replay = fixtures.topUp(card.cardId(), topupId, 50_000, null, agent())
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(replay).isEqualTo(first);
        assertAccount(card.accountId(), 50_000, 0);
        assertThat(entries(card.accountId(), "TOPUP")).isEqualTo(1);
        // Même clé pour une autre recharge : conflit, rien de crédité
        fixtures.topUp(card.cardId(), topupId, 60_000, null, agent())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertAccount(card.accountId(), 50_000, 0);
    }

    @Test
    void a_topup_beyond_the_kyc_ceiling_is_refused_until_the_kyc_level_is_raised() throws Exception {
        IssuedCard card = fixtures.prepaid(fixtures.holder(0), "BASIC");
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 150_000, null, agent()).andExpect(status().isCreated());

        // 1 500 + 600 > 2 000 MAD : refusée, rien de crédité ni d'inscrit
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 60_000, null, agent())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PLAFOND_KYC_DEPASSE"));
        assertAccount(card.accountId(), 150_000, 0);
        assertThat(entries(card.accountId(), "TOPUP")).isEqualTo(1);
        // Pile au plafond : acceptée
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 50_000, null, agent()).andExpect(status().isCreated());

        kyc(card.accountId(), "VERIFIED")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kycLevel").value("VERIFIED"))
                .andExpect(jsonPath("$.maxBalance").value(VERIFIED_CEILING));
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 60_000, null, agent()).andExpect(status().isCreated());
        assertAccount(card.accountId(), 260_000, 0);

        // Redescendre sous le solde actuel est refusé
        kyc(card.accountId(), "BASIC")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PLAFOND_KYC_DEPASSE"));
    }

    @Test
    void a_client_tops_up_from_their_current_account() throws Exception {
        Holder holder = fixtures.holder(80_000);
        IssuedCard card = fixtures.prepaid(holder, null);
        UUID topupId = UUID.randomUUID();

        fixtures.topUp(card.cardId(), topupId, 30_000, holder.currentAccountId(), client(holder.userId()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sourceAccountId").value(holder.currentAccountId().toString()));

        assertAccount(card.accountId(), 30_000, 0);
        assertAccount(holder.currentAccountId(), 50_000, 0);
        assertThat(jdbc.queryForObject("SELECT account_id FROM ledger_entries WHERE operation_id = ? "
                + "AND entry_type = 'TRANSFER_OUT'", UUID.class, topupId)).isEqualTo(holder.currentAccountId());
        // Rejeu avec la même source : même réponse ; avec une autre source (espèces) : conflit
        fixtures.topUp(card.cardId(), topupId, 30_000, holder.currentAccountId(), client(holder.userId()))
                .andExpect(status().isOk());
        fixtures.topUp(card.cardId(), topupId, 30_000, null, agent())
                .andExpect(status().isConflict());
        assertAccount(holder.currentAccountId(), 50_000, 0);
    }

    @Test
    void a_client_cannot_create_money_nor_use_another_holders_account() throws Exception {
        Holder holder = fixtures.holder(0);
        Holder other = fixtures.holder(100_000);
        IssuedCard card = fixtures.prepaid(holder, null);

        fixtures.topUp(card.cardId(), UUID.randomUUID(), 10_000, null, client(holder.userId()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPTE_INVALIDE"));
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 10_000, other.currentAccountId(), client(holder.userId()))
                .andExpect(status().isNotFound());
        // Même l'agent ne finance pas la prépayée d'un porteur avec le compte d'un autre
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 10_000, other.currentAccountId(), agent())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPTE_INVALIDE"));
        // La prépayée d'un autre porteur n'existe pas pour ce client
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 10_000, other.currentAccountId(), client(other.userId()))
                .andExpect(status().isNotFound());
        assertAccount(card.accountId(), 0, 0);
        assertAccount(other.currentAccountId(), 100_000, 0);
    }

    @Test
    void a_topup_from_an_insufficient_account_is_rolled_back_entirely() throws Exception {
        Holder holder = fixtures.holder(5_000);
        IssuedCard card = fixtures.prepaid(holder, null);
        UUID topupId = UUID.randomUUID();

        fixtures.topUp(card.cardId(), topupId, 8_000, holder.currentAccountId(), client(holder.userId()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("SOLDE_INSUFFISANT"));

        // Le crédit de la prépayée (fait avant le débit) est annulé avec le reste
        assertAccount(card.accountId(), 0, 0);
        assertAccount(holder.currentAccountId(), 5_000, 0);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ledger_entries WHERE operation_id = ?", Long.class,
                topupId)).isZero();
    }

    @Test
    void a_prepaid_card_never_goes_into_overdraft() throws Exception {
        IssuedCard card = fixtures.prepaid(fixtures.holder(0), null);
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 5_000, null, agent()).andExpect(status().isCreated());

        fixtures.authorize(UUID.randomUUID(), card, 5_001, "POS")
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("SOLDE_INSUFFISANT"));
        fixtures.authorize(UUID.randomUUID(), card, 5_000, "POS")
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        fixtures.authorize(UUID.randomUUID(), card, 1, "POS")
                .andExpect(jsonPath("$.declineCode").value("SOLDE_INSUFFISANT"));
        assertAccount(card.accountId(), 0, 5_000);
    }

    @Test
    void a_prepaid_account_is_not_fed_by_deposits_and_a_classic_card_is_not_topped_up() throws Exception {
        Holder holder = fixtures.holder(0);
        IssuedCard prepaid = fixtures.prepaid(holder, null);
        IssuedCard classic = fixtures.issueCard(holder.currentAccountId(), holder.userId(), null, null);

        mvc.perform(post("/api/issuer/accounts/" + prepaid.accountId() + "/deposits").with(agent())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositId\":\"" + UUID.randomUUID() + "\",\"amount\":900000}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPTE_INVALIDE"));
        fixtures.topUp(classic.cardId(), UUID.randomUUID(), 1_000, null, agent())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPERATION_NON_SUPPORTEE"));
        close(classic.cardId(), client(holder.userId()), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPERATION_NON_SUPPORTEE"));
        mvc.perform(post("/api/issuer/cards").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + prepaid.accountId() + "\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPTE_INVALIDE"));
        assertAccount(prepaid.accountId(), 0, 0);
    }

    @Test
    void closing_with_an_authorization_in_progress_is_refused() throws Exception {
        Holder holder = fixtures.holder(0);
        IssuedCard card = fixtures.prepaid(holder, null);
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 10_000, null, agent()).andExpect(status().isCreated());
        fixtures.authorize(UUID.randomUUID(), card, 4_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        close(card.cardId(), client(holder.userId()), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROVISIONS_EN_COURS"));

        // Tout est annulé : carte active, solde intact
        mvc.perform(get("/api/issuer/cards/" + card.cardId()).with(agent()))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        assertAccount(card.accountId(), 6_000, 4_000);
    }

    @Test
    void closing_refunds_the_balance_to_the_current_account_once() throws Exception {
        Holder holder = fixtures.holder(1_000);
        IssuedCard card = fixtures.prepaid(holder, null);
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 12_345, null, agent()).andExpect(status().isCreated());

        String first = close(card.cardId(), client(holder.userId()), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.card.status").value("CLOSED"))
                .andExpect(jsonPath("$.card.closedAt").exists())
                .andExpect(jsonPath("$.refundedAmount").value(12_345))
                .andExpect(jsonPath("$.refundAccountId").value(holder.currentAccountId().toString()))
                .andReturn().getResponse().getContentAsString();
        String again = close(card.cardId(), agent(), null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(json(again)).isEqualTo(json(first));
        assertAccount(holder.currentAccountId(), 13_345, 0);
        mvc.perform(get("/api/issuer/accounts/" + card.accountId()).with(agent()))
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.available").value(0));
        assertThat(entries(holder.currentAccountId(), "TRANSFER_IN")).isEqualTo(1);

        // Une carte close ne sert plus à rien
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 1_000, null, agent())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CARTE_CLOSE"));
        fixtures.authorize(UUID.randomUUID(), card, 100, "POS")
                .andExpect(jsonPath("$.declineCode").value("CARTE_BLOQUEE"));
        mvc.perform(post("/api/issuer/cards/" + card.cardId() + "/unblock").with(agent()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CARTE_CLOSE"));
        kyc(card.accountId(), "FULL").andExpect(jsonPath("$.code").value("CARTE_CLOSE"));
    }

    @Test
    void a_stolen_prepaid_can_still_be_closed_to_recover_the_money_on_a_chosen_account() throws Exception {
        Holder holder = fixtures.holder(0);
        IssuedCard card = fixtures.prepaid(holder, null);
        fixtures.topUp(card.cardId(), UUID.randomUUID(), 7_000, null, agent()).andExpect(status().isCreated());
        mvc.perform(post("/api/issuer/cards/" + card.cardId() + "/block").with(client(holder.userId()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"STOLEN\"}"))
                .andExpect(status().isOk());

        // Le compte prépayé lui-même n'est pas un compte de remboursement
        close(card.cardId(), agent(), card.accountId())
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("COMPTE_INVALIDE"));
        close(card.cardId(), agent(), holder.currentAccountId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refundedAmount").value(7_000));
        assertAccount(holder.currentAccountId(), 7_000, 0);
    }

    private ResultActions close(UUID cardId,
            RequestPostProcessor caller, UUID refundAccountId)
            throws Exception {
        var request = post("/api/issuer/cards/" + cardId + "/close").with(caller);
        if (refundAccountId != null) {
            request.contentType(MediaType.APPLICATION_JSON).content("{\"refundAccountId\":\"" + refundAccountId + "\"}");
        }
        return mvc.perform(request);
    }

    private ResultActions kyc(UUID accountId, String level) throws Exception {
        return mvc.perform(put("/api/issuer/accounts/" + accountId + "/kyc").with(agent())
                .contentType(MediaType.APPLICATION_JSON).content("{\"kycLevel\":\"" + level + "\"}"));
    }

    private long entries(UUID accountId, String type) {
        return jdbc.queryForObject("SELECT count(*) FROM ledger_entries WHERE account_id = ? AND entry_type = ?",
                Long.class, accountId, type);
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

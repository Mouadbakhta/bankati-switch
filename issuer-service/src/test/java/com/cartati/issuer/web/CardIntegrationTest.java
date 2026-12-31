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

import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.cartati.issuer.common.card.Luhn;
import com.cartati.issuer.common.card.PanMasker;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.crypto.CardDigests;
import com.cartati.issuer.crypto.PanCipher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Émission et cycle de vie des cartes à travers l'API, sur PostgreSQL. */
@ExtendWith(OutputCaptureExtension.class)
class CardIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PanCipher panCipher;
    @Autowired
    private CardDigests digests;

    /** Critère d'acceptation du lot L05. */
    @Test
    void an_issued_pan_passes_luhn_and_never_appears_in_clear_in_database_or_logs(CapturedOutput output)
            throws Exception {
        UUID userId = UUID.randomUUID();
        String accountId = openAccount(userId);

        JsonNode issued = json(issue(accountId)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn().getResponse().getContentAsString());
        String pan = issued.get("pan").asText();
        String cvv = issued.get("cvv").asText();
        String cardId = issued.at("/card/id").asText();

        // PAN de la banque, valide Luhn, masqué dans la vue carte
        assertThat(pan).hasSize(16).startsWith("453210");
        assertThat(Luhn.isValid(pan)).isTrue();
        assertThat(cvv).matches("\\d{3}");
        assertThat(issued.at("/card/maskedPan").asText()).isEqualTo(PanMasker.mask(pan));
        assertThat(issued.at("/card/expiryYear").asInt()).isEqualTo(YearMonth.now(ZoneOffset.UTC).getYear() + 3);

        // En base : ni le PAN ni le CVV en clair, dans aucune colonne (BYTEA lu en texte et en hexadécimal)
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM cards WHERE id = ?::uuid", cardId);
        String hexPan = HexFormat.of().formatHex(pan.getBytes(StandardCharsets.US_ASCII));
        row.forEach((column, value) -> {
            String text = value instanceof byte[] bytes
                    ? new String(bytes, StandardCharsets.ISO_8859_1) + HexFormat.of().formatHex(bytes)
                    : String.valueOf(value);
            assertThat(text).as(column).doesNotContain(pan).doesNotContain(hexPan);
        });
        assertThat(row.get("cvv_hash")).isNotEqualTo(cvv);
        // ... mais il est retrouvable : déchiffrement AES-GCM et recherche par HMAC
        assertThat(panCipher.decrypt((byte[]) row.get("pan_encrypted"))).isEqualTo(pan);
        assertThat(row.get("pan_hash")).isEqualTo(digests.panHash(pan));
        assertThat(digests.cvvMatches(pan, cvv, (String) row.get("cvv_hash"))).isTrue();

        // Les consultations ne renvoient jamais le PAN
        String view = mvc.perform(get("/api/issuer/cards/" + cardId).with(client(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pan").doesNotExist())
                .andExpect(jsonPath("$.cvv").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(view).doesNotContain(pan);

        // Logs : la carte émise est journalisée sous forme masquée uniquement
        assertThat(output.getAll()).contains(PanMasker.mask(pan)).doesNotContain(pan);
    }

    @Test
    void the_cardholder_lists_his_cards_and_another_client_sees_nothing() throws Exception {
        UUID userId = UUID.randomUUID();
        String accountId = openAccount(userId);
        String cardId = json(issue(accountId).andReturn().getResponse().getContentAsString()).at("/card/id").asText();

        mvc.perform(get("/api/issuer/accounts/" + accountId + "/cards").with(client(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(cardId))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"));
        mvc.perform(get("/api/issuer/cards/" + cardId).with(client(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CARTE_INCONNUE"));
        mvc.perform(post("/api/issuer/cards/" + cardId + "/block").with(client(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"STOLEN\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void the_cardholder_blocks_and_unblocks_but_an_opposition_is_definitive() throws Exception {
        UUID userId = UUID.randomUUID();
        String cardId = json(issue(openAccount(userId)).andReturn().getResponse().getContentAsString())
                .at("/card/id").asText();

        block(cardId, userId, "TEMPORARY").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"))
                .andExpect(jsonPath("$.blockReason").value("TEMPORARY"));
        mvc.perform(post("/api/issuer/cards/" + cardId + "/unblock").with(client(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        block(cardId, userId, "LOST").andExpect(status().isOk());
        mvc.perform(post("/api/issuer/cards/" + cardId + "/unblock").with(agent()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OPPOSITION_DEFINITIVE"));
        block(cardId, userId, "UNKNOWN").andExpect(status().isBadRequest());
    }

    @Test
    void limits_are_validated() throws Exception {
        UUID userId = UUID.randomUUID();
        String cardId = json(issue(openAccount(userId)).andReturn().getResponse().getContentAsString())
                .at("/card/id").asText();

        limits(cardId, userId, 100000, 300000).andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyLimit").value(100000))
                .andExpect(jsonPath("$.monthlyLimit").value(300000));
        limits(cardId, userId, 300000, 100000).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PLAFONDS_INVALIDES"));
        limits(cardId, userId, 100000, 99000000).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PLAFONDS_INVALIDES"));
    }

    @Test
    void issuing_requires_the_back_office_and_an_existing_account() throws Exception {
        String accountId = openAccount(UUID.randomUUID());
        mvc.perform(post("/api/issuer/cards").with(client(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"accountId\":\"" + accountId + "\"}"))
                .andExpect(status().isForbidden());
        issue(UUID.randomUUID().toString())
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMPTE_INCONNU"));
        mvc.perform(post("/api/issuer/cards").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + accountId + "\",\"dailyLimit\":900000,\"monthlyLimit\":100}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PLAFONDS_INVALIDES"));
    }

    private ResultActions issue(String accountId) throws Exception {
        return mvc.perform(post("/api/issuer/cards").with(agent()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"accountId\":\"" + accountId + "\"}"));
    }

    private ResultActions block(String cardId, UUID userId, String reason) throws Exception {
        return mvc.perform(post("/api/issuer/cards/" + cardId + "/block").with(client(userId))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}"));
    }

    private ResultActions limits(String cardId, UUID userId, long daily, long monthly) throws Exception {
        return mvc.perform(put("/api/issuer/cards/" + cardId + "/limits").with(client(userId))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"dailyLimit\":" + daily + ",\"monthlyLimit\":" + monthly + "}"));
    }

    private String openAccount(UUID userId) throws Exception {
        String body = mvc.perform(post("/api/issuer/cardholders").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"firstName\":\"Yassine\",\"lastName\":\"Bennani\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json(body).at("/accounts/0/id").asText();
    }

    private JsonNode json(String body) throws Exception {
        return objectMapper.readTree(body);
    }
}

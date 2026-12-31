package com.cartati.issuer.reconciliation;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.service;
import static com.cartati.issuer.support.TestJwt.user;
import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.cartati.issuer.SwitchStubIntegrationTest;
import com.cartati.issuer.support.ClearingFiles;
import com.cartati.issuer.support.IssuerFixtures;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.client.WireMock;

/**
 * Réconciliation de bout en bout chez l'émetteur : vraies captures et vrais remboursements (API de C), fichier
 * servi par un switch simulé, job Spring Batch sur PostgreSQL. Les opérations de chaque test sont redatées dans
 * une journée passée qui lui est propre (les autres tests capturent « maintenant »).
 */
class ReconciliationIntegrationTest extends SwitchStubIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;

    private IssuerFixtures fixtures;
    private IssuerFixtures.IssuedCard card;

    @BeforeEach
    void setUp() throws Exception {
        fixtures = new IssuerFixtures(mvc, objectMapper);
        card = fixtures.cardWithBalance(1_000_000);
    }

    /** Capture réelle chez C, redatée à {@code at}. */
    private UUID capturedAt(long amount, Instant at) throws Exception {
        UUID tx = fixtures.captured(card, amount);
        jdbc.update("UPDATE authorizations SET captured_at = ? WHERE transaction_id = ?", at.atOffset(ZoneOffset.UTC), tx);
        return tx;
    }

    /** Remboursement réel chez C, redaté à {@code at}. */
    private UUID refundedAt(UUID tx, long amount, Instant at) throws Exception {
        UUID refundId = UUID.randomUUID();
        fixtures.refund(refundId, tx, amount).andExpect(status().isOk());
        jdbc.update("UPDATE refunds SET created_at = ? WHERE refund_id = ?", at.atOffset(ZoneOffset.UTC), refundId);
        return refundId;
    }

    private String maskedPan(UUID tx) {
        return jdbc.queryForObject("SELECT masked_pan FROM authorizations WHERE transaction_id = ?", String.class, tx);
    }

    private ResultActions reconcile(UUID fileId) throws Exception {
        return mvc.perform(post("/api/issuer/reconciliations").with(agent())
                .contentType(MediaType.APPLICATION_JSON).content("{\"fileId\":\"" + fileId + "\"}"));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    @Test
    void a_file_that_matches_the_issuer_operations_is_reconciled_without_discrepancy() throws Exception {
        ClearingFiles file = ClearingFiles.day("BANK_C", LocalDate.parse("2025-05-01"));
        Instant noon = file.noon();
        UUID first = capturedAt(1250, noon);
        UUID second = capturedAt(4000, noon.plusSeconds(60));
        UUID refund = refundedAt(second, 1000, noon.plusSeconds(120));
        file.capture(first, 1250, noon).capture(second, 4000, noon.plusSeconds(60))
                .refund(second, refund, 1000, noon.plusSeconds(120)).servedBy(SWITCH);

        JsonNode reconciliation = body(reconcile(file.fileId()).andExpect(status().isCreated()));

        assertThat(reconciliation.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(reconciliation.get("businessDate").asText()).isEqualTo("2025-05-01");
        assertThat(reconciliation.get("fileLineCount").asInt()).isEqualTo(3);
        assertThat(reconciliation.get("issuerLineCount").asInt()).isEqualTo(3);
        assertThat(reconciliation.get("fileCaptureTotal").asLong()).isEqualTo(5250);
        assertThat(reconciliation.get("issuerCaptureTotal").asLong()).isEqualTo(5250);
        assertThat(reconciliation.get("issuerRefundTotal").asLong()).isEqualTo(1000);
        assertThat(reconciliation.get("matchedCount").asInt()).isEqualTo(3);
        assertThat(reconciliation.get("discrepancyCount").asInt()).isZero();
        assertThat(reconciliation.get("discrepancies")).isEmpty();

        mvc.perform(get("/api/issuer/reconciliations").param("businessDate", "2025-05-01").with(agent()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fileId").value(file.fileId().toString()))
                .andExpect(jsonPath("$[0].discrepancies").doesNotExist());
    }

    @Test
    void a_missing_transaction_on_either_side_and_a_different_amount_are_detected() throws Exception {
        ClearingFiles file = ClearingFiles.day("BANK_C", LocalDate.parse("2025-05-02"));
        Instant noon = file.noon();
        UUID same = capturedAt(1000, noon);
        UUID partial = capturedAt(2000, noon.plusSeconds(10));
        UUID refunded = capturedAt(3000, noon.plusSeconds(20));
        UUID refundNotInFile = refundedAt(refunded, 500, noon.plusSeconds(30));
        UUID unknownToIssuer = UUID.randomUUID();
        // Opération d'une autre journée (non utilisée par les autres tests) : hors période, ni comptée ni signalée
        capturedAt(9999, noon.minusSeconds(30L * 24 * 3600));
        file.capture(same, 1000, noon)
                .capture(partial, 2500, noon.plusSeconds(10))
                .capture(refunded, 3000, noon.plusSeconds(20))
                .capture(unknownToIssuer, 4000, noon.plusSeconds(40))
                .servedBy(SWITCH);

        UUID reconciliationId = UUID.fromString(body(reconcile(file.fileId()).andExpect(status().isCreated()))
                .get("reconciliationId").asText());

        mvc.perform(get("/api/issuer/reconciliations/" + reconciliationId).with(user(UUID.randomUUID(), "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.fileLineCount").value(4))
                .andExpect(jsonPath("$.issuerLineCount").value(4))
                .andExpect(jsonPath("$.issuerCaptureTotal").value(6000))
                .andExpect(jsonPath("$.issuerRefundTotal").value(500))
                .andExpect(jsonPath("$.matchedCount").value(2))
                .andExpect(jsonPath("$.discrepancyCount").value(3))
                .andExpect(jsonPath("$.discrepancies.length()").value(3))
                .andExpect(jsonPath("$.discrepancies[0].type").value("MANQUANT_CHEZ_EMETTEUR"))
                .andExpect(jsonPath("$.discrepancies[0].lineType").value("CAPTURE"))
                .andExpect(jsonPath("$.discrepancies[0].transactionId").value(unknownToIssuer.toString()))
                .andExpect(jsonPath("$.discrepancies[0].fileAmount").value(4000))
                .andExpect(jsonPath("$.discrepancies[0].issuerAmount").doesNotExist())
                .andExpect(jsonPath("$.discrepancies[0].maskedPan").value(ClearingFiles.PAN))
                .andExpect(jsonPath("$.discrepancies[1].type").value("MANQUANT_DANS_FICHIER"))
                .andExpect(jsonPath("$.discrepancies[1].lineType").value("REFUND"))
                .andExpect(jsonPath("$.discrepancies[1].transactionId").value(refunded.toString()))
                .andExpect(jsonPath("$.discrepancies[1].refundId").value(refundNotInFile.toString()))
                .andExpect(jsonPath("$.discrepancies[1].issuerAmount").value(500))
                .andExpect(jsonPath("$.discrepancies[1].fileAmount").doesNotExist())
                .andExpect(jsonPath("$.discrepancies[1].maskedPan").value(maskedPan(refunded)))
                .andExpect(jsonPath("$.discrepancies[2].type").value("MONTANT_DIFFERENT"))
                .andExpect(jsonPath("$.discrepancies[2].transactionId").value(partial.toString()))
                .andExpect(jsonPath("$.discrepancies[2].fileAmount").value(2500))
                .andExpect(jsonPath("$.discrepancies[2].issuerAmount").value(2000));
    }

    @Test
    void a_file_altered_in_transit_is_recorded_invalid_without_any_matching() throws Exception {
        ClearingFiles file = ClearingFiles.day("BANK_C", LocalDate.parse("2025-05-03"));
        UUID tx = capturedAt(1000, file.noon());
        file.capture(tx, 1000, file.noon());
        file.servedBy(SWITCH, file.content().replace(";1000;", ";100000;"));

        reconcile(file.fileId()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("INVALID_FILE"))
                .andExpect(jsonPath("$.invalidReason").value(org.hamcrest.Matchers.containsString("Empreinte")))
                .andExpect(jsonPath("$.discrepancyCount").value(0))
                .andExpect(jsonPath("$.discrepancies").isEmpty());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reconciliation_lines l JOIN reconciliations r "
                + "ON r.id = l.reconciliation_id WHERE r.file_id = ?", Integer.class, file.fileId())).isZero();
    }

    @Test
    void the_same_file_is_reconciled_once_and_replayed_afterwards() throws Exception {
        ClearingFiles file = ClearingFiles.day("BANK_C", LocalDate.parse("2025-05-04"));
        UUID tx = capturedAt(700, file.noon());
        file.capture(tx, 700, file.noon()).servedBy(SWITCH);
        String id = body(reconcile(file.fileId()).andExpect(status().isCreated())).get("reconciliationId").asText();

        reconcile(file.fileId()).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.reconciliationId").value(id));

        SWITCH.verify(1, getRequestedFor(urlEqualTo("/api/switch/clearing/files/" + file.fileId() + "/content")));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reconciliations WHERE file_id = ?", Integer.class,
                file.fileId())).isEqualTo(1);
    }

    @Test
    void an_unreachable_switch_leaves_nothing_behind_and_the_reconciliation_can_be_asked_again() throws Exception {
        ClearingFiles file = ClearingFiles.day("BANK_C", LocalDate.parse("2025-05-05"));
        SWITCH.stubFor(WireMock.get(urlMatching("/api/switch/clearing/files/.*")).willReturn(aResponse().withStatus(500)));

        reconcile(file.fileId()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SWITCH_INDISPONIBLE"));
        // Retry Resilience4j : 3 essais (GET sans effet de bord)
        SWITCH.verify(3, getRequestedFor(urlEqualTo("/api/switch/clearing/files/" + file.fileId())));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reconciliations WHERE file_id = ?", Integer.class,
                file.fileId())).isZero();

        SWITCH.resetAll();
        file.servedBy(SWITCH);
        reconcile(file.fileId()).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void an_unknown_file_or_a_file_of_another_bank_is_refused() throws Exception {
        reconcile(UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("FICHIER_INCONNU"));

        ClearingFiles foreign = ClearingFiles.day("BANK_X", LocalDate.parse("2025-05-06")).servedBy(SWITCH);
        reconcile(foreign.fileId()).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("FICHIER_INVALIDE"));
        SWITCH.verify(0, getRequestedFor(urlEqualTo("/api/switch/clearing/files/" + foreign.fileId() + "/content")));
    }

    @Test
    void only_the_back_office_reads_and_runs_reconciliations() throws Exception {
        mvc.perform(get("/api/issuer/reconciliations").with(client(UUID.randomUUID()))).andExpect(status().isForbidden());
        mvc.perform(get("/api/issuer/reconciliations").with(service())).andExpect(status().isForbidden());
        mvc.perform(post("/api/issuer/reconciliations").with(user(UUID.randomUUID(), "MERCHANT"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"fileId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/issuer/reconciliations/" + UUID.randomUUID()).with(agent()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECONCILIATION_INCONNUE"));
        mvc.perform(post("/api/issuer/reconciliations").with(agent()).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
    }
}

package com.cartati.issuer.reconciliation;

import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import com.cartati.issuer.common.kafka.CartatiTopics;
import com.cartati.issuer.KafkaIntegrationTest;
import com.cartati.issuer.support.ClearingFiles;
import com.cartati.issuer.support.Contracts;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Fichier annoncé sur clearing.file.ready (vrai Kafka) → téléchargement chez le switch simulé → réconciliation. */
class ReconciliationKafkaIntegrationTest extends KafkaIntegrationTest {

    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void resetSwitch() {
        SWITCH.resetAll();
    }

    private String announcement(ClearingFiles file, String issuerId) throws Exception {
        AnnouncedFile a = file.announced();
        String payload = objectMapper.writeValueAsString(new ClearingFileReady(UUID.randomUUID(),
                ClearingFileReady.TYPE, a.fileId(), issuerId, a.businessDate(), a.sequence(), a.periodStart(),
                a.periodEnd(), a.lineCount(), a.captureTotal(), a.refundTotal(), a.captureTotal() - a.refundTotal(),
                a.checksum(), "/api/switch/clearing/files/" + a.fileId() + "/content", a.periodEnd(), Instant.now()));
        Contracts.assertValidEvent(CartatiTopics.CLEARING_FILE_READY, payload);
        return payload;
    }

    private Integer reconciliations(UUID fileId) {
        return jdbc.queryForObject("SELECT count(*) FROM reconciliations WHERE file_id = ? AND status = 'COMPLETED'",
                Integer.class, fileId);
    }

    @Test
    @Disabled("Contrat absent du dépôt : events.yaml")
    void an_announced_file_is_downloaded_and_reconciled_once_even_if_announced_twice() throws Exception {
        ClearingFiles file = ClearingFiles.day("BANK_C", LocalDate.parse("2025-07-01"));
        file.capture(UUID.randomUUID(), 2500, file.noon()).servedBy(SWITCH);
        String event = announcement(file, "BANK_C");

        kafka.send(CartatiTopics.CLEARING_FILE_READY, file.fileId().toString(), event).get();
        kafka.send(CartatiTopics.CLEARING_FILE_READY, file.fileId().toString(), event).get();

        await().atMost(Duration.ofSeconds(30)).until(() -> reconciliations(file.fileId()) == 1);
        // L'unique ligne du fichier est inconnue de l'émetteur : écart détecté sans intervention
        assertThat(jdbc.queryForObject("SELECT d.discrepancy_type FROM reconciliation_discrepancies d "
                + "JOIN reconciliations r ON r.id = d.reconciliation_id WHERE r.file_id = ?", String.class,
                file.fileId())).isEqualTo("MANQUANT_CHEZ_EMETTEUR");
        await().pollDelay(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5))
                .until(() -> reconciliations(file.fileId()) == 1);
        SWITCH.verify(1, getRequestedFor(urlMatching("/api/switch/clearing/files/" + file.fileId() + "/content")));
    }

    @Test
    @Disabled("Contrat absent du dépôt : events.yaml")
    void a_file_announced_for_another_bank_is_ignored() throws Exception {
        ClearingFiles other = ClearingFiles.day("BANK_X", LocalDate.parse("2025-07-02")).servedBy(SWITCH);
        ClearingFiles mine = ClearingFiles.day("BANK_C", LocalDate.parse("2025-07-02")).servedBy(SWITCH);

        kafka.send(CartatiTopics.CLEARING_FILE_READY, other.fileId().toString(), announcement(other, "BANK_X")).get();
        kafka.send(CartatiTopics.CLEARING_FILE_READY, mine.fileId().toString(), announcement(mine, "BANK_C")).get();

        await().atMost(Duration.ofSeconds(30)).until(() -> reconciliations(mine.fileId()) == 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM reconciliations WHERE file_id = ?", Integer.class,
                other.fileId())).isZero();
        SWITCH.verify(0, getRequestedFor(urlMatching("/api/switch/clearing/files/" + other.fileId() + ".*")));
    }
}

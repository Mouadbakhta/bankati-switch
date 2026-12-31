package com.cartati.issuer.reconciliation;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.cartati.issuer.common.kafka.CartatiTopics;
import com.cartati.issuer.common.kafka.InvalidEventException;
import com.cartati.issuer.common.web.TransactionContext;
import com.cartati.issuer.config.IssuerProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Consommateur du topic {@code clearing.file.ready} : réconcilie les fichiers de cette banque. Idempotent par
 * fichier (une réconciliation par {@code fileId}, un doublon est rejoué sans rien refaire), pas par eventId : la
 * réconciliation s'étend sur plusieurs transactions. Switch injoignable : reprises puis DLT ; message
 * illisible ou fichier inconnu du switch : DLT sans reprise.
 */
@Component
public class ClearingFileListener {

    private static final Logger log = LoggerFactory.getLogger(ClearingFileListener.class);

    private final ReconciliationService reconciliations;
    private final ObjectMapper json;
    private final String issuerId;

    public ClearingFileListener(ReconciliationService reconciliations, ObjectMapper json, IssuerProperties properties) {
        this.reconciliations = reconciliations;
        this.json = json;
        this.issuerId = properties.issuerId();
    }

    @KafkaListener(topics = CartatiTopics.CLEARING_FILE_READY)
    public void onClearingFile(ConsumerRecord<String, String> record) {
        ClearingFileReady event = read(record.value());
        if (!issuerId.equals(event.issuerId())) {
            log.debug("Fichier de compensation pour l'émetteur {} : ignoré", event.issuerId());
            return;
        }
        // Corrélation des logs par le fichier (pas de transaction unique)
        try (TransactionContext.Scope ignored = TransactionContext.open(event.fileId())) {
            ReconciliationService.Result result = reconciliations.reconcile(event.announced());
            if (result.replayed()) {
                log.info("Fichier de compensation {} déjà réconcilié : annonce ignorée", event.fileId());
            }
        } catch (ClearingFileNotFoundException | ForeignClearingFileException e) {
            throw new InvalidEventException(e.getMessage(), e);
        } catch (ReconciliationInProgressException e) {
            log.info("Fichier de compensation {} en cours de réconciliation par une autre voie", event.fileId());
        }
    }

    private ClearingFileReady read(String value) {
        try {
            ClearingFileReady event = json.readValue(value, ClearingFileReady.class);
            if (event == null || !event.hasRequiredFields()) {
                throw new InvalidEventException("Annonce de fichier incomplète (champs obligatoires du contrat absents)");
            }
            return event;
        } catch (JsonProcessingException e) {
            throw new InvalidEventException("Annonce de fichier illisible", e);
        }
    }
}

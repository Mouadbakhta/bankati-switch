package com.cartati.issuer.event;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.cartati.issuer.common.kafka.CartatiTopics;
import com.cartati.issuer.common.kafka.InvalidEventException;
import com.cartati.issuer.common.transaction.IllegalTransitionException;
import com.cartati.issuer.common.web.TransactionContext;
import com.cartati.issuer.config.IssuerProperties;
import com.cartati.issuer.service.ReversalEventHandler;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Consommateur du topic {@code payment.reversal}. Message illisible, incomplet ou impossible à appliquer
 * (transaction déjà capturée) : DLT sans reprise ; erreur transitoire (base) : reprises puis DLT.
 */
@Component
public class ReversalListener {

    private static final Logger log = LoggerFactory.getLogger(ReversalListener.class);

    private final ReversalEventHandler handler;
    private final ObjectMapper json;
    private final String issuerId;

    public ReversalListener(ReversalEventHandler handler, ObjectMapper json, IssuerProperties properties) {
        this.handler = handler;
        this.json = json;
        this.issuerId = properties.issuerId();
    }

    @KafkaListener(topics = CartatiTopics.PAYMENT_REVERSAL)
    public void onReversal(ConsumerRecord<String, String> record) {
        PaymentReversalRequested event = read(record.value());
        if (!issuerId.equals(event.issuerId())) {
            log.debug("Reversal pour l'émetteur {} : ignoré", event.issuerId());
            return;
        }
        try (TransactionContext.Scope ignored = TransactionContext.open(event.transactionId())) {
            handler.handle(event);
        } catch (IllegalTransitionException e) {
            throw new InvalidEventException("Reversal impossible : " + e.getMessage(), e);
        }
    }

    private PaymentReversalRequested read(String value) {
        try {
            PaymentReversalRequested event = json.readValue(value, PaymentReversalRequested.class);
            if (event == null || !event.hasRequiredFields()) {
                throw new InvalidEventException("Reversal incomplet (champs obligatoires du contrat absents)");
            }
            return event;
        } catch (JsonProcessingException e) {
            throw new InvalidEventException("Reversal illisible", e);
        }
    }
}

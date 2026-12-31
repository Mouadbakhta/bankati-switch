package com.cartati.issuer.common.kafka;

import java.time.Clock;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Inscrit un événement dans l'outbox, dans la transaction de l'appelant : ils sont validés ou annulés ensemble. */
@Component
public class OutboxWriter {

    private final OutboxStore store;
    private final ObjectMapper json;
    private final Clock clock;

    public OutboxWriter(OutboxStore store, ObjectMapper json, Clock clock) {
        this.store = store;
        this.json = json;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String topic, CartatiEvent event) {
        // Clé = transactionId : Kafka garde l'ordre des événements d'une même transaction
        store.insert(new OutboxEvent(event.eventId(), topic, event.transactionId().toString(), event.eventType(),
                event.transactionId(), serialize(event)), clock.instant());
    }

    private String serialize(CartatiEvent event) {
        try {
            return json.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Événement " + event.eventType() + " non sérialisable", e);
        }
    }
}

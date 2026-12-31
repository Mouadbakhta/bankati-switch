package com.cartati.issuer.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.kafka.ProcessedEvents;
import com.cartati.issuer.event.PaymentReversalRequested;

/**
 * Reversal reçu par Kafka : idempotent par {@code eventId} (table processed_events) ET par transaction (voir
 * {@link ReversalService}). L'inscription de l'eventId, le reversal et son accusé sont dans UNE transaction :
 * un échec annule tout et le message sera repris.
 */
@Service
public class ReversalEventHandler {

    static final String CONSUMER = "issuer-service.reversal";

    private static final Logger log = LoggerFactory.getLogger(ReversalEventHandler.class);

    private final ProcessedEvents processedEvents;
    private final ReversalService reversals;

    public ReversalEventHandler(ProcessedEvents processedEvents, ReversalService reversals) {
        this.processedEvents = processedEvents;
        this.reversals = reversals;
    }

    @Transactional
    public void handle(PaymentReversalRequested event) {
        if (!processedEvents.firstDelivery(event.eventId(), CONSUMER)) {
            log.info("Reversal {} déjà traité (même événement livré deux fois) : ignoré", event.eventId());
            return;
        }
        reversals.reverse(event.transactionId(), event.reason(), event.amount());
    }
}

package com.cartati.issuer.common.kafka;

import java.time.Instant;
import java.util.UUID;

/** Champs communs des événements d'une transaction. */
public interface CartatiEvent {

    /** Unique par événement : les consommateurs s'en servent pour reconnaître un doublon. */
    UUID eventId();

    String eventType();

    UUID transactionId();

    Instant occurredAt();
}

package com.cartati.issuer.common.kafka;

import java.util.UUID;

/** Ligne de la table outbox_events en attente de publication. */
record OutboxEvent(UUID id, String topic, String key, String eventType, UUID transactionId, String payload) {
}

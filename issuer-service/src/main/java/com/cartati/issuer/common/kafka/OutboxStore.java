package com.cartati.issuer.common.kafka;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Accès SQL à la table outbox_events (migration V5). */
@Repository
class OutboxStore {

    private static final int MAX_ERROR_LENGTH = 500;

    private final JdbcTemplate jdbc;

    OutboxStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void insert(OutboxEvent event, Instant createdAt) {
        jdbc.update("INSERT INTO outbox_events (id, topic, message_key, event_type, transaction_id, payload, "
                        + "created_at, attempts) VALUES (?, ?, ?, ?, ?, ?, ?, 0)",
                event.id(), event.topic(), event.key(), event.eventType(), event.transactionId(), event.payload(),
                createdAt.atOffset(ZoneOffset.UTC));
    }

    /** Plus anciens événements en attente ; ceux qu'une autre réplique publie déjà sont ignorés. */
    List<OutboxEvent> lockPending(int limit) {
        return jdbc.query("SELECT id, topic, message_key, event_type, transaction_id, payload FROM outbox_events "
                        + "WHERE published_at IS NULL ORDER BY created_at LIMIT ? FOR UPDATE SKIP LOCKED",
                (rs, i) -> new OutboxEvent(rs.getObject("id", UUID.class), rs.getString("topic"),
                        rs.getString("message_key"), rs.getString("event_type"),
                        rs.getObject("transaction_id", UUID.class), rs.getString("payload")), limit);
    }

    void markPublished(UUID id, Instant publishedAt) {
        jdbc.update("UPDATE outbox_events SET published_at = ?, attempts = attempts + 1, last_error = NULL WHERE id = ?",
                publishedAt.atOffset(ZoneOffset.UTC), id);
    }

    void markFailed(UUID id, String error) {
        String stored = error.length() > MAX_ERROR_LENGTH ? error.substring(0, MAX_ERROR_LENGTH) : error;
        jdbc.update("UPDATE outbox_events SET attempts = attempts + 1, last_error = ? WHERE id = ?", stored, id);
    }
}

package com.cartati.issuer.support;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;

/** Lecture de la table outbox_events dans les tests (relais désactivé : les événements y restent). */
public final class Outbox {

    private Outbox() {
    }

    public record Row(String topic, String key, String eventType, String payload, boolean published) {
    }

    /** Événements d'une transaction, dans l'ordre d'écriture. */
    public static List<Row> of(JdbcTemplate jdbc, UUID transactionId) {
        return jdbc.query("SELECT topic, message_key, event_type, payload, published_at FROM outbox_events "
                        + "WHERE transaction_id = ? ORDER BY created_at, id",
                (rs, i) -> new Row(rs.getString("topic"), rs.getString("message_key"), rs.getString("event_type"),
                        rs.getString("payload"), rs.getTimestamp("published_at") != null), transactionId);
    }

    public static List<Row> of(JdbcTemplate jdbc, UUID transactionId, String topic) {
        return of(jdbc, transactionId).stream().filter(row -> row.topic().equals(topic)).toList();
    }
}

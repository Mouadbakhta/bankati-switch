package com.cartati.issuer.idempotency;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Table {@code idempotency_records} et verrou de traitement d'une clé. */
@Repository
class IdempotencyStore {

    private final JdbcTemplate jdbc;

    IdempotencyStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    record StoredResponse(String requestHash, int status, String body) {
    }

    /** Verrou PostgreSQL non bloquant, tenu jusqu'à la fin de la transaction. Faux : la clé est en cours ailleurs. */
    boolean tryLock(IdempotentOperation operation, String key) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(hashtextextended(?, 0))",
                Boolean.class, operation + "|" + key));
    }

    Optional<StoredResponse> find(IdempotentOperation operation, String key) {
        return jdbc.query("SELECT request_hash, http_status, response_body FROM idempotency_records "
                        + "WHERE operation = ? AND idempotency_key = ?",
                (rs, i) -> new StoredResponse(rs.getString("request_hash"), rs.getInt("http_status"),
                        rs.getString("response_body")), operation.name(), key).stream().findFirst();
    }

    void save(IdempotentOperation operation, String key, StoredResponse response, Instant now) {
        jdbc.update("INSERT INTO idempotency_records (operation, idempotency_key, request_hash, http_status, "
                        + "response_body, created_at) VALUES (?, ?, ?, ?, ?, ?)", operation.name(), key,
                response.requestHash(), response.status(), response.body(), Timestamp.from(now));
    }
}

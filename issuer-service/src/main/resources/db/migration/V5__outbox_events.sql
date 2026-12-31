-- Transactional outbox et consommateurs idempotents (cartati-commons, com.cartati.commons.kafka).
-- outbox_events : événement écrit dans la transaction qui change l'état métier, publié ensuite sur Kafka par le
-- relais (FOR UPDATE SKIP LOCKED). processed_events : eventId déjà
-- traités par un consommateur (Kafka livre « au moins une fois »).
CREATE TABLE outbox_events (
    id              UUID         PRIMARY KEY,
    topic           VARCHAR(100) NOT NULL,
    message_key     VARCHAR(100) NOT NULL,
    event_type      VARCHAR(60)  NOT NULL,
    transaction_id  UUID         NOT NULL,
    payload         TEXT         NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at    TIMESTAMP WITH TIME ZONE,
    attempts        INTEGER      NOT NULL,
    last_error      VARCHAR(500)
);
CREATE INDEX ix_outbox_events_pending ON outbox_events (created_at) WHERE published_at IS NULL;

CREATE TABLE processed_events (
    event_id      UUID        NOT NULL,
    consumer      VARCHAR(64) NOT NULL,
    processed_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (event_id, consumer)
);

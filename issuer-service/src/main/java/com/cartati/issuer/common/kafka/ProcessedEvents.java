package com.cartati.issuer.common.kafka;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Événements déjà traités, par consommateur (table processed_events) : Kafka peut livrer deux fois un message. */
@Component
public class ProcessedEvents {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ProcessedEvents(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Inscrit l'événement dans la transaction qui applique son effet : si elle échoue, l'inscription disparaît et le
     * message sera repris.
     *
     * @return faux si ce consommateur a déjà traité l'événement
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean firstDelivery(UUID eventId, String consumer) {
        return jdbc.update("INSERT INTO processed_events (event_id, consumer, processed_at) VALUES (?, ?, ?) "
                + "ON CONFLICT DO NOTHING", eventId, consumer, clock.instant().atOffset(ZoneOffset.UTC)) == 1;
    }
}

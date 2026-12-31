package com.cartati.issuer.common.kafka;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Réglages Kafka du service (préfixe {@code cartati.kafka}). */
@ConfigurationProperties("cartati.kafka")
public record CartatiKafkaProperties(
        @DefaultValue Outbox outbox,
        @DefaultValue Retry retry,
        @DefaultValue Topics topics
) {

    /**
     * @param relayEnabled faux : les événements restent dans la table outbox_events
     * @param pollInterval pause entre deux lectures de la table
     * @param batchSize    événements lus par passage
     * @param sendTimeout  attente maximale de l'accusé du broker, au-dessus de {@code delivery.timeout.ms}
     */
    public record Outbox(
            @DefaultValue("true") boolean relayEnabled,
            @DefaultValue("1s") Duration pollInterval,
            @DefaultValue("100") int batchSize,
            @DefaultValue("15s") Duration sendTimeout
    ) {
    }

    /**
     * @param maxAttempts nombre total de traitements d'un message avant la DLT
     * @param backoff     attente avant la première reprise, doublée à chaque reprise suivante
     */
    public record Retry(
            @DefaultValue("3") int maxAttempts,
            @DefaultValue("1s") Duration backoff
    ) {
    }

    public record Topics(@DefaultValue("3") int partitions) {
    }
}

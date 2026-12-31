package com.cartati.issuer.common.kafka;

import java.time.Clock;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.RetriableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publie sur Kafka les événements en attente dans l'outbox. Un événement n'est marqué publié qu'après l'accusé du
 * broker ; en cas d'erreur il reste en attente pour le passage suivant. Un arrêt entre l'accusé et le COMMIT le
 * publie une seconde fois : la livraison est « au moins une fois », les consommateurs sont idempotents.
 */
@Component
@ConditionalOnProperty(name = "cartati.kafka.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxStore store;
    private final KafkaOperations<String, String> kafka;
    private final Clock clock;
    private final int batchSize;
    private final Duration sendTimeout;

    public OutboxRelay(OutboxStore store, KafkaOperations<String, String> kafka, Clock clock,
                       CartatiKafkaProperties properties) {
        this.store = store;
        this.kafka = kafka;
        this.clock = clock;
        this.batchSize = properties.outbox().batchSize();
        this.sendTimeout = properties.outbox().sendTimeout();
    }

    @Transactional
    public void publishPending() {
        Set<String> blockedKeys = new HashSet<>();
        for (OutboxEvent event : store.lockPending(batchSize)) {
            if (blockedKeys.contains(event.key())) {
                // Un événement plus ancien de la même transaction attend encore : garder leur ordre
                continue;
            }
            try {
                send(event);
                store.markPublished(event.id(), clock.instant());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (ExecutionException | TimeoutException | KafkaException e) {
                Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
                log.warn("Événement {} ({}) non publié sur {}, nouvel essai au prochain passage : {}", event.id(),
                        event.eventType(), event.topic(), cause.toString());
                store.markFailed(event.id(), cause.toString());
                blockedKeys.add(event.key());
                if (cause instanceof TimeoutException || cause instanceof RetriableException) {
                    // Broker injoignable : les événements suivants attendraient le même délai pour rien
                    return;
                }
            }
        }
    }

    private void send(OutboxEvent event) throws InterruptedException, ExecutionException, TimeoutException {
        ProducerRecord<String, String> record = new ProducerRecord<>(event.topic(), event.key(), event.payload());
        KafkaHeaders.setTransactionId(record, event.transactionId());
        kafka.send(record).get(sendTimeout.toMillis(), TimeUnit.MILLISECONDS);
    }
}

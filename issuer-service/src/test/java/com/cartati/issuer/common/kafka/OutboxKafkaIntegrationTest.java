package com.cartati.issuer.common.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.cartati.issuer.KafkaIntegrationTest;
import com.cartati.issuer.support.Outbox;

/** Outbox, relais et consommateur idempotent contre un vrai Kafka, sans les specs du contrat. */
class OutboxKafkaIntegrationTest extends KafkaIntegrationTest {

    record ProbeEvent(UUID eventId, String eventType, UUID transactionId, Instant occurredAt) implements CartatiEvent {
    }

    @Autowired
    private OutboxWriter outbox;
    @Autowired
    private TransactionTemplate transactions;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private JdbcTemplate jdbc;

    private static ProbeEvent probe(UUID transactionId) {
        return new ProbeEvent(UUID.randomUUID(), "Probe", transactionId, Instant.now());
    }

    @Test
    void a_committed_event_reaches_kafka_and_is_marked_published() {
        UUID transactionId = UUID.randomUUID();
        transactions.executeWithoutResult(tx -> outbox.enqueue(CartatiTopics.PAYMENT_STATUS, probe(transactionId)));

        assertThat(records(CartatiTopics.PAYMENT_STATUS, transactionId, 1, Duration.ofSeconds(30))).singleElement()
                .satisfies(record -> assertThat(KafkaHeaders.transactionId(record)).contains(transactionId));
        await().atMost(Duration.ofSeconds(10)).until(() -> Outbox.of(jdbc, transactionId).get(0).published());
    }

    @Test
    void a_rolled_back_event_is_never_written() {
        UUID transactionId = UUID.randomUUID();
        transactions.executeWithoutResult(tx -> {
            outbox.enqueue(CartatiTopics.PAYMENT_STATUS, probe(transactionId));
            tx.setRollbackOnly();
        });

        assertThat(Outbox.of(jdbc, transactionId)).isEmpty();
    }

    @Test
    void a_reversal_delivered_twice_is_handled_and_acknowledged_once() throws Exception {
        UUID transactionId = UUID.randomUUID();
        String reversal = """
                {"eventId":"%s","eventType":"PaymentReversalRequested","transactionId":"%s","issuerId":"BANK_C",
                 "reason":"ISSUER_TIMEOUT","amount":4000}""".formatted(UUID.randomUUID(), transactionId);
        kafka.send(CartatiTopics.PAYMENT_REVERSAL, transactionId.toString(), reversal).get();
        kafka.send(CartatiTopics.PAYMENT_REVERSAL, transactionId.toString(), reversal).get();

        await().atMost(Duration.ofSeconds(30)).until(() -> !Outbox.of(jdbc, transactionId).isEmpty());
        assertThat(records(CartatiTopics.PAYMENT_STATUS, transactionId, 2, Duration.ofSeconds(5))).singleElement()
                .satisfies(ack -> assertThat(ack.value()).contains("\"reversalResult\":\"TOMBSTONED\""));
    }
}

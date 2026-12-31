package com.cartati.issuer.event;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import com.cartati.issuer.common.kafka.CartatiEvent;
import com.cartati.issuer.common.kafka.OutboxWriter;
import com.cartati.issuer.common.kafka.ProcessedEvents;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.Outbox;

/** Les tables de l'outbox et des événements traités (migration V5) conviennent aux composants de cartati-commons. */
class OutboxSchemaIntegrationTest extends PostgresIntegrationTest {

    record ProbeEvent(UUID eventId, String eventType, UUID transactionId, Instant occurredAt) implements CartatiEvent {
    }

    @Autowired
    OutboxWriter outbox;
    @Autowired
    ProcessedEvents processed;
    @Autowired
    TransactionTemplate transactions;
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void an_event_written_in_a_committed_transaction_waits_in_the_outbox() {
        UUID transactionId = UUID.randomUUID();
        transactions.executeWithoutResult(status -> outbox.enqueue("payment.status",
                new ProbeEvent(UUID.randomUUID(), "Probe", transactionId, Instant.parse("2026-12-12T10:00:00Z"))));

        assertThat(Outbox.of(jdbc, transactionId)).singleElement()
                .satisfies(row -> {
                    assertThat(row.key()).isEqualTo(transactionId.toString());
                    assertThat(row.published()).isFalse();
                    assertThat(row.payload()).contains("\"occurredAt\":\"2026-12-12T10:00:00Z\"");
                });
    }

    @Test
    void a_second_delivery_of_the_same_event_is_recognized() {
        UUID eventId = UUID.randomUUID();
        Boolean first = transactions.execute(status -> processed.firstDelivery(eventId, "issuer-service"));
        Boolean second = transactions.execute(status -> processed.firstDelivery(eventId, "issuer-service"));
        Boolean otherConsumer = transactions.execute(status -> processed.firstDelivery(eventId, "autre"));

        assertThat(first).isTrue();
        assertThat(second).isFalse();
        assertThat(otherConsumer).isTrue();
    }
}

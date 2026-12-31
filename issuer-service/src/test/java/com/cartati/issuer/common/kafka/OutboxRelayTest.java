package com.cartati.issuer.common.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.RecordTooLargeException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.support.SendResult;

class OutboxRelayTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");
    private static final int BATCH = 10;

    private final OutboxStore store = mock();
    private final KafkaOperations<String, String> kafka = mock();
    private OutboxRelay relay;

    @BeforeEach
    void setUp() {
        relay = new OutboxRelay(store, kafka, Clock.fixed(NOW, ZoneOffset.UTC), new CartatiKafkaProperties(
                new CartatiKafkaProperties.Outbox(true, Duration.ofSeconds(1), BATCH, Duration.ofMillis(50)),
                new CartatiKafkaProperties.Retry(3, Duration.ofSeconds(1)), new CartatiKafkaProperties.Topics(1)));
    }

    private static OutboxEvent event(UUID transactionId) {
        return new OutboxEvent(UUID.randomUUID(), "payment.status", transactionId.toString(), "Probe", transactionId,
                "{\"n\":\"" + UUID.randomUUID() + "\"}");
    }

    private void pending(OutboxEvent... events) {
        when(store.lockPending(BATCH)).thenReturn(List.of(events));
    }

    private void kafkaAnswers(OutboxEvent event, CompletableFuture<SendResult<String, String>> answer) {
        when(kafka.send(payloadOf(event))).thenReturn(answer);
    }

    private static ProducerRecord<String, String> payloadOf(OutboxEvent event) {
        return argThat(record -> record != null && record.value().equals(event.payload()));
    }

    private static CompletableFuture<SendResult<String, String>> acknowledged() {
        return CompletableFuture.completedFuture(null);
    }

    @Test
    void an_acknowledged_event_is_sent_with_its_key_and_header_then_marked_published() {
        OutboxEvent event = event(UUID.randomUUID());
        pending(event);
        kafkaAnswers(event, acknowledged());

        relay.publishPending();

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.captor();
        verify(kafka).send(sent.capture());
        assertThat(sent.getValue().topic()).isEqualTo("payment.status");
        assertThat(sent.getValue().key()).isEqualTo(event.key());
        assertThat(sent.getValue().value()).isEqualTo(event.payload());
        assertThat(new String(sent.getValue().headers().lastHeader("X-Transaction-Id").value(),
                StandardCharsets.UTF_8)).isEqualTo(event.transactionId().toString());
        verify(store).markPublished(event.id(), NOW);
        verify(store, never()).markFailed(any(), any());
    }

    @Test
    void without_acknowledgement_the_event_stays_pending_and_the_run_stops() {
        OutboxEvent silent = event(UUID.randomUUID());
        OutboxEvent next = event(UUID.randomUUID());
        pending(silent, next);
        kafkaAnswers(silent, new CompletableFuture<>());

        relay.publishPending();

        verify(store).markFailed(eq(silent.id()), contains("TimeoutException"));
        verify(store, never()).markPublished(any(), any());
        verify(kafka, never()).send(payloadOf(next));
    }

    @Test
    void an_unreachable_broker_keeps_every_event_for_the_next_run() {
        OutboxEvent first = event(UUID.randomUUID());
        OutboxEvent second = event(UUID.randomUUID());
        pending(first, second);
        when(kafka.send(payloadOf(first))).thenThrow(new KafkaException("Send failed",
                new org.apache.kafka.common.errors.TimeoutException("no metadata")));

        relay.publishPending();

        verify(store).markFailed(eq(first.id()), contains("no metadata"));
        verify(store, never()).markPublished(any(), any());
        verify(kafka, never()).send(payloadOf(second));
    }

    @Test
    void a_refused_event_blocks_only_the_later_events_of_its_transaction() {
        UUID transactionId = UUID.randomUUID();
        OutboxEvent refused = event(transactionId);
        OutboxEvent sameTransaction = event(transactionId);
        OutboxEvent other = event(UUID.randomUUID());
        pending(refused, sameTransaction, other);
        kafkaAnswers(refused, CompletableFuture.failedFuture(new RecordTooLargeException("too large")));
        kafkaAnswers(other, acknowledged());

        relay.publishPending();

        verify(store).markFailed(eq(refused.id()), contains("too large"));
        verify(kafka, never()).send(payloadOf(sameTransaction));
        verify(store).markPublished(other.id(), NOW);
    }

    @Test
    void an_event_that_failed_is_published_by_the_next_run() {
        OutboxEvent event = event(UUID.randomUUID());
        pending(event);
        when(kafka.send(payloadOf(event)))
                .thenReturn(CompletableFuture.failedFuture(new RecordTooLargeException("too large")))
                .thenReturn(acknowledged());

        relay.publishPending();
        verify(store, never()).markPublished(any(), any());
        relay.publishPending();

        verify(store).markPublished(event.id(), NOW);
    }

    @Test
    void nothing_is_sent_when_the_outbox_is_empty() {
        when(store.lockPending(anyInt())).thenReturn(List.of());

        relay.publishPending();

        verify(kafka, never()).send(any(ProducerRecord.class));
    }
}

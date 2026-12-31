package com.cartati.issuer.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.common.kafka.CartatiTopics;
import com.cartati.issuer.common.kafka.KafkaHeaders;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.KafkaIntegrationTest;
import com.cartati.issuer.domain.ReversalReason;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.ReversalTombstoneRepository;
import com.cartati.issuer.support.Contracts;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Reversal reçu par Kafka (topic payment.reversal) et accusé publié sur payment.status, contre un vrai Kafka. */
class ReversalKafkaIntegrationTest extends KafkaIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private AuthorizationRepository authorizationRepository;
    @Autowired
    private ReversalTombstoneRepository tombstoneRepository;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    private String reversalEvent(UUID eventId, UUID transactionId, String issuerId) throws Exception {
        String payload = objectMapper.writeValueAsString(new PaymentReversalRequested(eventId,
                PaymentReversalRequested.TYPE, transactionId, issuerId, "BANK_A", "M-0001",
                ReversalReason.ISSUER_TIMEOUT, 4_000L, "MAD", 1, Instant.now(), Instant.now()));
        Contracts.assertValidEvent(CartatiTopics.PAYMENT_REVERSAL, payload);
        return payload;
    }

    private void publish(UUID transactionId, String payload) throws Exception {
        kafka.send(CartatiTopics.PAYMENT_REVERSAL, transactionId.toString(), payload).get();
    }

    @Test
    @Disabled("Contrat absent du dépôt : events.yaml")
    void a_reversal_event_releases_the_hold_and_is_acknowledged_once_even_if_delivered_twice() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(50_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 4_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        String event = reversalEvent(UUID.randomUUID(), transactionId, "BANK_C");
        publish(transactionId, event);
        publish(transactionId, event);

        await().atMost(Duration.ofSeconds(30)).until(() ->
                authorizationRepository.findById(transactionId).orElseThrow().getStatus() == TransactionStatus.ANNULEE);
        List<ConsumerRecord<String, String>> acks = records(CartatiTopics.PAYMENT_STATUS, transactionId, 2,
                Duration.ofSeconds(8));
        assertThat(acks).singleElement().satisfies(ack -> {
            assertThat(ack.value()).contains("\"reversalResult\":\"RELEASED\"").contains("\"source\":\"ISSUER\"");
            assertThat(KafkaHeaders.transactionId(ack)).contains(transactionId);
        });
        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(50_000));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(0));
    }

    @Test
    @Disabled("Contrat absent du dépôt : events.yaml")
    void a_reversal_for_another_issuer_is_ignored() throws Exception {
        UUID transactionId = UUID.randomUUID();
        publish(transactionId, reversalEvent(UUID.randomUUID(), transactionId, "BANK_X"));
        UUID marker = UUID.randomUUID();
        publish(marker, reversalEvent(UUID.randomUUID(), marker, "BANK_C"));

        // Les deux messages vont dans l'ordre de leurs partitions : on attend que le second soit traité
        await().atMost(Duration.ofSeconds(30)).until(() -> tombstoneRepository.existsById(marker));
        assertThat(tombstoneRepository.existsById(transactionId)).isFalse();
    }

    /** Sans events.yaml (lot 2) : seul l'effet du message est vérifié, pas son format. */
    @Test
    void a_reversal_event_cancels_the_authorization_and_releases_its_hold() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(50_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 4_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        publish(transactionId, objectMapper.writeValueAsString(new PaymentReversalRequested(UUID.randomUUID(),
                PaymentReversalRequested.TYPE, transactionId, "BANK_C", "BANK_A", "M-0001",
                ReversalReason.ISSUER_TIMEOUT, 4_000L, "MAD", 1, Instant.now(), Instant.now())));

        await().atMost(Duration.ofSeconds(30)).until(() ->
                authorizationRepository.findById(transactionId).orElseThrow().getStatus() == TransactionStatus.ANNULEE);
        assertThat(records(CartatiTopics.PAYMENT_STATUS, transactionId, 1, Duration.ofSeconds(30))).singleElement()
                .satisfies(ack -> assertThat(ack.value()).contains("\"reversalResult\":\"RELEASED\""));
        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(50_000));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(0));
    }

    @Test
    void an_unreadable_reversal_goes_to_the_dead_letter_topic() throws Exception {
        UUID key = UUID.randomUUID();
        kafka.send(CartatiTopics.PAYMENT_REVERSAL, key.toString(), "{\"eventType\":\"PaymentReversalRequested\"}").get();

        assertThat(records(CartatiTopics.PAYMENT_REVERSAL + ".DLT", key, 1, Duration.ofSeconds(30))).hasSize(1);
    }
}

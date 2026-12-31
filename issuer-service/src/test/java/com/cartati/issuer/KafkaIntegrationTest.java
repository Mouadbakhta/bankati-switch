package com.cartati.issuer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.kafka.KafkaContainer;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

/**
 * Tests contre un vrai Kafka (même version que l'environnement commun) : relais de l'outbox actif, consommateurs
 * démarrés, topics créés. Contexte Spring distinct de celui des tests sans Kafka (propriétés différentes).
 */
@TestPropertySource(properties = {
        "spring.kafka.admin.auto-create=true",
        "spring.kafka.listener.auto-startup=true",
        "cartati.kafka.outbox.relay-enabled=true",
        "cartati.kafka.outbox.poll-interval=200ms",
        "cartati.kafka.retry.backoff=100ms",
        "cartati.kafka.topics.partitions=2",
        "logging.level.org.apache.kafka=WARN"
})
public abstract class KafkaIntegrationTest extends PostgresIntegrationTest {

    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:3.9.1");

    /**
     * Switch simulé (fichiers de compensation). Déclaré ici et pas dans un seul test : tous les tests Kafka partagent
     * ainsi UN contexte Spring, donc un seul consommateur du groupe issuer-service (un second contexte en cache se
     * partagerait les partitions et lirait les messages des autres tests).
     */
    protected static final WireMockServer SWITCH = new WireMockServer(WireMockConfiguration.options().dynamicPort());

    static {
        KAFKA.start();
        SWITCH.start();
    }

    @DynamicPropertySource
    static void kafka(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("cartati.issuer.reconciliation.switch-base-url", SWITCH::baseUrl);
    }

    /** Messages d'un topic portant cette clé (transactionId), lus depuis le début, pendant au plus {@code wait}. */
    protected static List<ConsumerRecord<String, String>> records(String topic, UUID key, int expected, Duration wait) {
        Map<String, Object> config = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(config)) {
            consumer.subscribe(List.of(topic));
            long deadline = System.currentTimeMillis() + wait.toMillis();
            while (found.size() < expected && System.currentTimeMillis() < deadline) {
                for (ConsumerRecord<String, String> record : consumer.poll(Duration.ofMillis(300))) {
                    if (key.toString().equals(record.key())) {
                        found.add(record);
                    }
                }
            }
        }
        return found;
    }
}

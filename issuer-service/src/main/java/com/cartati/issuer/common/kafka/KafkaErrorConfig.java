package com.cartati.issuer.common.kafka;

import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.LoggingProducerListener;
import org.springframework.kafka.support.ProducerListener;

/** Échec d'un consommateur : quelques reprises, puis {@code <topic>.DLT} ; message invalide : DLT sans reprise. */
@Configuration
public class KafkaErrorConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaErrorConfig.class);

    /** Partition choisie par Kafka d'après la clé : la DLT peut avoir moins de partitions que le topic. */
    private static final int ANY_PARTITION = -1;

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaOperations<String, String> kafka,
                                                 CartatiKafkaProperties properties) {
        DeadLetterPublishingRecoverer deadLetters = new DeadLetterPublishingRecoverer(kafka, (record, failure) -> {
            log.error("Message {}-{}@{} envoyé en DLT", record.topic(), record.partition(), record.offset(), failure);
            return new TopicPartition(record.topic() + CartatiTopics.DLT_SUFFIX, ANY_PARTITION);
        });
        ExponentialBackOffWithMaxRetries backOff =
                new ExponentialBackOffWithMaxRetries(properties.retry().maxAttempts() - 1);
        backOff.setInitialInterval(properties.retry().backoff().toMillis());
        backOff.setMultiplier(2);
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(deadLetters, backOff);
        errorHandler.addNotRetryableExceptions(InvalidEventException.class);
        return errorHandler;
    }

    /** Le listener par défaut recopie le contenu des messages dans les logs quand un envoi échoue. */
    @Bean
    public ProducerListener<Object, Object> kafkaProducerListener() {
        LoggingProducerListener<Object, Object> listener = new LoggingProducerListener<>();
        listener.setIncludeContents(false);
        return listener;
    }
}

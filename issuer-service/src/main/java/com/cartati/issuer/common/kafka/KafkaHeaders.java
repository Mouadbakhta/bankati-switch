package com.cartati.issuer.common.kafka;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;

import com.cartati.issuer.common.web.TransactionContext;

/** En-tête Kafka du transactionId : même nom que l'en-tête HTTP. */
public final class KafkaHeaders {

    private KafkaHeaders() {
    }

    public static Optional<UUID> transactionId(ConsumerRecord<?, ?> record) {
        Header header = record.headers().lastHeader(TransactionContext.HEADER);
        return header == null ? Optional.empty()
                : TransactionContext.parse(new String(header.value(), StandardCharsets.UTF_8));
    }

    static void setTransactionId(ProducerRecord<?, ?> record, UUID transactionId) {
        record.headers().add(TransactionContext.HEADER, transactionId.toString().getBytes(StandardCharsets.UTF_8));
    }
}

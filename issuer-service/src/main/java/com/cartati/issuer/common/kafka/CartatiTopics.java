package com.cartati.issuer.common.kafka;

import java.util.Arrays;
import java.util.stream.Stream;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Component;

/** Noms des topics lus ou publiés par l'émetteur, et leur déclaration avec leur DLT. */
@Component
public class CartatiTopics {

    public static final String PAYMENT_REVERSAL = "payment.reversal";
    public static final String PAYMENT_STATUS = "payment.status";
    public static final String CLEARING_FILE_READY = "clearing.file.ready";

    static final String DLT_SUFFIX = ".DLT";

    private final int partitions;

    public CartatiTopics(CartatiKafkaProperties properties) {
        this.partitions = properties.topics().partitions();
    }

    public KafkaAdmin.NewTopics declare(String... names) {
        return new KafkaAdmin.NewTopics(Arrays.stream(names)
                .flatMap(name -> Stream.of(name, name + DLT_SUFFIX))
                .map(name -> TopicBuilder.name(name).partitions(partitions).build())
                .toArray(NewTopic[]::new));
    }
}

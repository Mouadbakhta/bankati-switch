package com.cartati.issuer.common.kafka;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

/** Lance le relais de l'outbox à intervalle régulier. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "cartati.kafka.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelayScheduling implements SchedulingConfigurer {

    private final OutboxRelay relay;
    private final CartatiKafkaProperties properties;

    public OutboxRelayScheduling(OutboxRelay relay, CartatiKafkaProperties properties) {
        this.relay = relay;
        this.properties = properties;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(relay::publishPending, properties.outbox().pollInterval());
    }
}

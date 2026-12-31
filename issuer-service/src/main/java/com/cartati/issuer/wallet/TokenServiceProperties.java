package com.cartati.issuer.wallet;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Token-service (équipe B) appelé pour l'ajout d'une carte au portefeuille (CFL-85). Défaut : Eureka ;
 * local : TOKEN_SERVICE_URL=http://localhost:8084.
 */
@ConfigurationProperties("cartati.issuer.token-service")
public record TokenServiceProperties(
        @DefaultValue("lb://token-service") String baseUrl,
        @DefaultValue("PT1S") Duration connectTimeout,
        @DefaultValue("PT3S") Duration readTimeout
) {
}

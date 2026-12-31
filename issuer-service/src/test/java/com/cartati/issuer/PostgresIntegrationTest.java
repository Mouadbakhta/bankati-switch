package com.cartati.issuer;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base des tests d'intégration : un seul PostgreSQL (même image que l'environnement commun) pour toute la
 * suite, démarré une fois et partagé par le contexte Spring mis en cache. Flyway y rejoue les migrations,
 * puis Hibernate les valide (ddl-auto=validate). Docker est donc requis par {@code mvn verify}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class PostgresIntegrationTest {

    @ServiceConnection
    protected static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }
}

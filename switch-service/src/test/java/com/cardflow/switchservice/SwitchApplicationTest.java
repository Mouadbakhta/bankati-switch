package com.cardflow.switchservice;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("local")
class SwitchApplicationTest {

    // Base jetable utilisée uniquement pendant les tests.
    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:16")
                    .withDatabaseName("bankati_switch_test")
                    .withUsername("test_user")
                    .withPassword("test_password");

    // Les propriétés du conteneur remplacent celles de la base locale.
    @DynamicPropertySource
    static void configureDataSource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void contextLoads() {
        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()", String.class);

        assertThat(database).isEqualTo(postgres.getDatabaseName());
    }

    @Test
    void flywayMigrationApplied() {
        Boolean tableExists = jdbcTemplate.queryForObject(
                "SELECT to_regclass('public.switch_transaction') IS NOT NULL",
                Boolean.class);

        Long successfulMigrations = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history "
                        + "WHERE version = '1' AND success = TRUE",
                Long.class);

        assertThat(tableExists).isTrue();
        assertThat(successfulMigrations).isEqualTo(1L);
    }

    @Test
    void healthEndpointIsUp() {
        ResponseEntity<JsonNode> response = restTemplate.getForEntity(
                "/actuator/health", JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("status").asText()).isEqualTo("UP");
    }
}
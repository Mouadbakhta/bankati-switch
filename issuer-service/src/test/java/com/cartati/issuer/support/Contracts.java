package com.cartati.issuer.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;

/**
 * Specs OpenAPI du service, commitées dans {@code issuer-service/contracts/}. Un écart entre un échange et la spec fait
 * échouer le test, donc la CI.
 */
public final class Contracts {

    /** Relatif au module : surefire s'exécute dans issuer-service/. */
    private static final Path DIR = Path.of("contracts");

    private Contracts() {
    }

    /** Valideur des échanges d'une spec ({@code issuer-service.yaml}...). */
    public static OpenApiInteractionValidator validator(String spec) {
        Path file = DIR.resolve(spec);
        assertThat(file).as("spec %s", file).exists();
        return OpenApiInteractionValidator.createForSpecificationUrl(file.toUri().toString())
                .withLevelResolver(LevelResolver.create()
                        // Tests : jeton posé par jwt() de spring-security-test, sans en-tête Authorization. Les
                        // règles d'accès sont testées par les tests d'intégration, pas par le contrat.
                        .withLevel("validation.request.security.missing", ValidationReport.Level.IGNORE)
                        .build())
                .build();
    }

    /**
     * Message Kafka validé contre events.yaml : chaque topic y est une pseudo-opération {@code POST /events/<topic>}
     * dont le corps est la valeur du message.
     */
    public static void assertValidEvent(String topic, String payload) {
        Request request = new SimpleRequest.Builder("POST", "/events/" + topic)
                .withContentType("application/json").withBody(payload).build();
        assertValid("message " + topic, validator("events.yaml").validateRequest(request));
    }

    /** Échoue avec la liste lisible des écarts au contrat. */
    public static void assertValid(String what, ValidationReport report) {
        List<String> errors = report.getMessages().stream()
                .filter(m -> m.getLevel() == ValidationReport.Level.ERROR)
                .map(m -> m.getKey() + " : " + m.getMessage())
                .toList();
        assertThat(errors).as("%s ne respecte pas le contrat", what).isEmpty();
    }
}

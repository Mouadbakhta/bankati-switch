package com.cartati.issuer.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.model.SimpleRequest;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.report.LevelResolver;
import com.atlassian.oai.validator.report.ValidationReport;

/**
 * Specs OpenAPI épinglées ({@code contracts.version}), copiées dans {@code target/contracts/} par
 * {@code scripts/fetch-contracts.sh} (lancé par Maven, profil fetch-contracts). Aucune copie n'est commitée ici.
 * <p>
 * Un écart entre un échange et la spec fait échouer le test, donc la CI : une régression de contrat ne
 * peut pas être fusionnée sans que la spec change d'abord, par Pull Request sur cartati-socle.
 */
public final class Contracts {

    /** Répertoire des specs, relatif au module (surefire s'exécute dans issuer-service/). */
    private static final Path DIR = Path.of(System.getProperty("cartati.contracts.dir", "../target/contracts"));
    private static final Path PINNED = Path.of(System.getProperty("cartati.contracts.pinned", "../contracts.version"));

    private Contracts() {
    }

    /** Valideur des échanges d'une spec ({@code acquirer.yaml}, {@code switch.yaml}...). */
    public static OpenApiInteractionValidator validator(String spec) {
        Path file = DIR.resolve(spec);
        assertPinnedVersion();
        assertThat(file).as("spec %s absente : lancer scripts/fetch-contracts.sh", file).exists();
        return OpenApiInteractionValidator.createForSpecificationUrl(file.toUri().toString())
                .withLevelResolver(LevelResolver.create()
                        // Tests : jeton posé par jwt() de spring-security-test, sans en-tête Authorization. Les
                        // règles d'accès sont testées par les tests d'intégration, pas par le contrat.
                        .withLevel("validation.request.security.missing", ValidationReport.Level.IGNORE)
                        .build())
                .build();
    }

    /** Les specs de target/contracts/ sont bien celles du tag épinglé (pas un reste d'un ancien build). */
    private static void assertPinnedVersion() {
        try {
            String pinned = Files.readString(PINNED).trim();
            String fetched = Files.readString(DIR.resolve("VERSION")).trim();
            assertThat(fetched).as("contrats périmés dans %s : relancer scripts/fetch-contracts.sh", DIR)
                    .isEqualTo(pinned);
        } catch (IOException e) {
            throw new AssertionError("contrats absents (" + DIR + ") : lancer scripts/fetch-contracts.sh", e);
        }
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

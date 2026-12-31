package com.cartati.issuer.common.web;

import java.util.Optional;
import java.util.UUID;

import org.slf4j.MDC;

/** Identifiant de la transaction en cours : clé du MDC ({@code tx=} dans les logs) et en-tête Kafka. */
public final class TransactionContext {

    /** En-tête des messages Kafka seulement : le contrat HTTP n'en a pas. */
    public static final String HEADER = "X-Transaction-Id";
    static final String MDC_KEY = "transactionId";

    private TransactionContext() {
    }

    /** À utiliser dans un try-with-resources : la fermeture remet le MDC dans son état précédent. */
    public static Scope open(UUID transactionId) {
        String previous = MDC.get(MDC_KEY);
        MDC.put(MDC_KEY, transactionId.toString());
        return new Scope(previous);
    }

    /** Pour toute la requête HTTP en cours, réponse d'erreur comprise : {@link RequestContextFilter} nettoie. */
    public static void set(UUID transactionId) {
        MDC.put(MDC_KEY, transactionId.toString());
    }

    public static Optional<String> current() {
        return Optional.ofNullable(MDC.get(MDC_KEY));
    }

    static void clear() {
        MDC.remove(MDC_KEY);
    }

    /** Identifiant lu dans un en-tête ; vide s'il est absent ou n'est pas un UUID. */
    public static Optional<UUID> parse(String header) {
        if (header == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(header.trim()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public static final class Scope implements AutoCloseable {

        private final String previous;

        private Scope(String previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            if (previous == null) {
                MDC.remove(MDC_KEY);
            } else {
                MDC.put(MDC_KEY, previous);
            }
        }
    }
}

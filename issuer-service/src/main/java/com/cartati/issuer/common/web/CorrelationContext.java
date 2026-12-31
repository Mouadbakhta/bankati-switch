package com.cartati.issuer.common.web;

import java.util.Optional;

import org.slf4j.MDC;

/** Identifiant de corrélation de la requête en cours ({@code corr=} dans les logs). */
public final class CorrelationContext {

    public static final String HEADER = "X-Correlation-Id";
    private static final String MDC_KEY = "correlationId";

    private CorrelationContext() {
    }

    public static Optional<String> current() {
        return Optional.ofNullable(MDC.get(MDC_KEY));
    }

    static void set(String correlationId) {
        MDC.put(MDC_KEY, correlationId);
    }

    static void clear() {
        MDC.remove(MDC_KEY);
    }
}

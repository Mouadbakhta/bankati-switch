package com.cartati.issuer.common.web;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import com.cartati.issuer.common.error.InvalidRequestException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Contexte d'une requête : {@code X-Correlation-Id} (repris, ou généré s'il est absent) et transactionId du chemin,
 * placés dans le MDC et retirés à la fin. Avant Spring Security : les réponses 401 et 403 les portent aussi.
 */
@Component("issuerRequestContextFilter")
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestContextFilter extends OncePerRequestFilter {

    private static final String UUID_PATTERN = "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}";
    private static final Pattern CANONICAL_UUID = Pattern.compile(UUID_PATTERN);
    private static final String AUTHORIZATIONS = "/api/issuer/authorizations";
    private static final Pattern TRANSACTION_PATH = Pattern.compile(AUTHORIZATIONS + "/(" + UUID_PATTERN + ")(?:/.*)?");

    private final HandlerExceptionResolver resolver;

    public RequestContextFilter(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        List<String> received = Collections.list(request.getHeaders(CorrelationContext.HEADER));
        boolean valid = received.size() == 1 && CANONICAL_UUID.matcher(received.getFirst()).matches();
        String correlationId = valid ? received.getFirst() : UUID.randomUUID().toString();
        CorrelationContext.set(correlationId);
        transactionId(request).ifPresent(TransactionContext::set);
        response.setHeader(CorrelationContext.HEADER, correlationId);
        try {
            if (!received.isEmpty() && !valid) {
                resolver.resolveException(request, response, null,
                        new InvalidRequestException("L'en-tête X-Correlation-Id doit être un UUID"));
                return;
            }
            chain.doFilter(request, response);
        } finally {
            CorrelationContext.clear();
            TransactionContext.clear();
        }
    }

    /**
     * Lu dans le chemin. Pour une nouvelle autorisation il n'est que dans le corps ; la clé d'idempotence, qui lui est
     * égale, permet de le citer même quand le corps est illisible.
     */
    private static Optional<UUID> transactionId(HttpServletRequest request) {
        Matcher path = TRANSACTION_PATH.matcher(request.getRequestURI());
        if (path.matches()) {
            return TransactionContext.parse(path.group(1));
        }
        return AUTHORIZATIONS.equals(request.getRequestURI())
                ? TransactionContext.parse(request.getHeader("Idempotency-Key")) : Optional.empty();
    }
}

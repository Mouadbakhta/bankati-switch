package com.cardflow.switchservice.filter;

import com.cardflow.switchservice.exception.ApiException;
import com.cardflow.switchservice.exception.ErrorCode;
import com.cardflow.switchservice.validation.RequestIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class CorrelationIdFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-Correlation-Id";
    public static final String CORRELATION_ID = CorrelationIdFilter.class.getName() + ".correlationId";
    public static final String TRANSACTION_ID = CorrelationIdFilter.class.getName() + ".transactionId";

    private final HandlerExceptionResolver resolver;

    public CorrelationIdFilter(
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        List<String> values = Collections.list(request.getHeaders(HEADER));
        boolean missing = values.isEmpty();
        boolean valid = values.size() == 1 && RequestIds.parse(values.getFirst()) != null;
        String correlationId = valid ? values.getFirst() : UUID.randomUUID().toString();

        Map<String, String> previous = MDC.getCopyOfContextMap();
        request.setAttribute(CORRELATION_ID, correlationId);
        response.setHeader(HEADER, correlationId);
        MDC.remove("transactionId");
        MDC.put("correlationId", correlationId);

        try {
            if (!missing && !valid) {
                resolver.resolveException(request, response, null,
                        new ApiException(ErrorCode.INVALID_REQUEST));
                return;
            }
            chain.doFilter(request, response);
        } finally {
            // Eviter la fuite de contexte entre deux requêtes du même thread.
            if (previous == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(previous);
            }
        }
    }
}

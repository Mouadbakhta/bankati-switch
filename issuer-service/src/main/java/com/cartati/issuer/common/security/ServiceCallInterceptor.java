package com.cartati.issuer.common.security;

import java.io.IOException;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;

import com.cartati.issuer.common.web.CorrelationContext;

/** Appels vers le switch et le token-service : identité de l'émetteur et corrélation de la requête en cours. */
@Component
public class ServiceCallInterceptor implements ClientHttpRequestInterceptor {

    private final ServiceCredentials credentials;

    public ServiceCallInterceptor(ServiceCredentials credentials) {
        this.credentials = credentials;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        request.getHeaders().set(ServiceCredentials.CLIENT_ID_HEADER, ServiceCredentials.ISSUER_CLIENT_ID);
        request.getHeaders().set(ServiceCredentials.CLIENT_SECRET_HEADER, credentials.issuerSecret());
        CorrelationContext.current().ifPresent(id -> request.getHeaders().set(CorrelationContext.HEADER, id));
        return execution.execute(request, body);
    }
}

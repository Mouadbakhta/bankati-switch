package com.cartati.issuer.common.security;

import java.io.IOException;

import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;

/** Ajoute le jeton de service de l'émetteur aux appels sortants (switch, token-service). */
public class ServiceTokenInterceptor implements ClientHttpRequestInterceptor {

    private final OAuth2AuthorizedClientManager clients;
    private final OAuth2AuthorizeRequest tokenRequest;

    ServiceTokenInterceptor(OAuth2AuthorizedClientManager clients, String registrationId, String principal) {
        this.clients = clients;
        this.tokenRequest = OAuth2AuthorizeRequest.withClientRegistrationId(registrationId).principal(principal).build();
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        request.getHeaders().setBearerAuth(token());
        return execution.execute(request, body);
    }

    /** Le gestionnaire garde le jeton et le renouvelle avant son expiration. */
    private String token() throws IOException {
        try {
            OAuth2AuthorizedClient client = clients.authorize(tokenRequest);
            if (client == null) {
                throw new IOException("Jeton de service non délivré");
            }
            return client.getAccessToken().getTokenValue();
        } catch (OAuth2AuthorizationException e) {
            // Traité par les clients HTTP comme une panne du service appelé (503), pas comme une erreur interne
            throw new IOException("Jeton de service indisponible : " + e.getError().getErrorCode(), e);
        }
    }
}

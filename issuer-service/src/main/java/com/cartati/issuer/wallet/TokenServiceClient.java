package com.cartati.issuer.wallet;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.loadbalancer.DeferringLoadBalancerInterceptor;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.cartati.issuer.common.security.ServiceTokenInterceptor;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;

/**
 * Provisioning d'un token chez le token-service (contrat token.yaml : POST /api/token/tokens), avec le jeton de
 * service de l'émetteur. Seul appel où le PAN quitte l'émetteur, dans le corps HTTPS vers le token-service, jamais
 * dans un log. Timeouts de connexion et de lecture ; CircuitBreaker {@code token-service} ; Retry autorisé car le
 * provisioning est idempotent (même carte et même appareil = même token).
 */
@Component
public class TokenServiceClient {

    private static final String LB_SCHEME = "lb";

    private final RestClient client;
    private final Retry retry;
    private final CircuitBreaker circuitBreaker;

    public TokenServiceClient(TokenServiceProperties properties,
                              ObjectProvider<RestClient.Builder> builders,
                              ObjectProvider<ServiceTokenInterceptor> serviceToken,
                              ObjectProvider<DeferringLoadBalancerInterceptor> loadBalancer,
                              RetryRegistry retries, CircuitBreakerRegistry circuitBreakers) {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.readTimeout());
        RestClient.Builder builder = builders.getObject().requestFactory(factory);
        serviceToken.ifAvailable(builder::requestInterceptor);
        URI uri = URI.create(properties.baseUrl());
        if (LB_SCHEME.equals(uri.getScheme())) {
            builder.requestInterceptor(loadBalancer.getObject()).baseUrl("http://" + uri.getAuthority());
        } else {
            builder.baseUrl(properties.baseUrl());
        }
        this.client = builder.build();
        this.retry = retries.retry("token-service");
        this.circuitBreaker = circuitBreakers.circuitBreaker("token-service");
    }

    /** Corps de la demande (contrat token.yaml : ProvisioningRequest). */
    record ProvisioningRequest(UUID cardId, UUID cardholderId, UUID userId, String deviceId, CardData card) {

        @Override
        public String toString() {
            return "ProvisioningRequest[cardId=" + cardId + ", deviceId=" + deviceId + ", card=***]";
        }
    }

    record CardData(String pan, int expiryMonth, int expiryYear) {

        @Override
        public String toString() {
            return "CardData[pan=***]";
        }
    }

    /** Réponse (contrat token.yaml : TokenView), sans PAN complet. */
    public record TokenView(String token, UUID cardId, String deviceId, String maskedPan, String status,
                            Instant createdAt) {
    }

    public TokenView provision(UUID cardId, UUID cardholderId, UUID userId, String deviceId, String pan,
                               int expiryMonth, int expiryYear) {
        ProvisioningRequest body = new ProvisioningRequest(cardId, cardholderId, userId, deviceId,
                new CardData(pan, expiryMonth, expiryYear));
        try {
            TokenView view = Retry.decorateSupplier(retry, CircuitBreaker.decorateSupplier(circuitBreaker,
                    () -> call(body))).get();
            if (view == null || view.token() == null) {
                throw new TokenServiceUnavailableException("réponse vide");
            }
            return view;
        } catch (CallNotPermittedException e) {
            throw new TokenServiceUnavailableException("circuit ouvert");
        }
    }

    private TokenView call(ProvisioningRequest body) {
        try {
            return client.post().uri("/api/token/tokens").contentType(MediaType.APPLICATION_JSON).body(body)
                    .retrieve().body(TokenView.class);
        } catch (RestClientResponseException e) {
            throw new TokenServiceUnavailableException("HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new TokenServiceUnavailableException(e.getClass().getSimpleName());
        } catch (IllegalArgumentException e) {
            // lb://token-service sans instance enregistrée dans Eureka
            throw new TokenServiceUnavailableException("aucune instance");
        }
    }
}

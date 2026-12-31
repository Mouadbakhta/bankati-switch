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

import com.cartati.issuer.common.security.ServiceCallInterceptor;
import com.cartati.issuer.config.IssuerProperties;
import com.cartati.issuer.domain.Card;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;

/**
 * Création d'un token chez le token-service (contrat ABC, section 7.2), avec l'identité de service de l'émetteur. Le
 * PAN ne sort jamais : seulement la référence de la carte, son BIN et ses 4 derniers chiffres. Timeouts de connexion
 * et de lecture, CircuitBreaker {@code token-service} ; pas de nouvel essai, le contrat ne dit pas l'appel idempotent.
 */
@Component
public class TokenServiceClient {

    private static final String LB_SCHEME = "lb";

    private final RestClient client;
    private final String issuerId;
    private final CircuitBreaker circuitBreaker;

    public TokenServiceClient(TokenServiceProperties properties,
                              ObjectProvider<RestClient.Builder> builders,
                              ServiceCallInterceptor serviceCall,
                              ObjectProvider<DeferringLoadBalancerInterceptor> loadBalancer,
                              CircuitBreakerRegistry circuitBreakers, IssuerProperties issuer) {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.readTimeout());
        RestClient.Builder builder = builders.getObject().requestFactory(factory)
                .requestInterceptor(serviceCall);
        URI uri = URI.create(properties.baseUrl());
        if (LB_SCHEME.equals(uri.getScheme())) {
            builder.requestInterceptor(loadBalancer.getObject()).baseUrl("http://" + uri.getAuthority());
        } else {
            builder.baseUrl(properties.baseUrl());
        }
        this.client = builder.build();
        this.issuerId = issuer.issuerId();
        this.circuitBreaker = circuitBreakers.circuitBreaker("token-service");
    }

    /** Corps de la demande (contrat ABC, section 7.2). */
    record ProvisioningRequest(String issuerId, String cardRef, String bin, String last4, String cardholderRef) {
    }

    public record TokenView(String token, String status, Instant createdAt) {
    }

    public TokenView provision(Card card) {
        // Forme masquée : 6 premiers et 4 derniers chiffres, inutile de déchiffrer le PAN
        String masked = card.getMaskedPan();
        ProvisioningRequest body = new ProvisioningRequest(issuerId, card.getCardRef(), masked.substring(0, 6),
                masked.substring(masked.length() - 4), card.getCardholderId().toString());
        try {
            TokenView view = circuitBreaker.executeSupplier(() -> call(body));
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
            return client.post().uri("/api/token/tokens")
                    // Obligatoire sur tout POST (section 3.1) ; la section 7.2 n'en fixe pas la valeur
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON).body(body)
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

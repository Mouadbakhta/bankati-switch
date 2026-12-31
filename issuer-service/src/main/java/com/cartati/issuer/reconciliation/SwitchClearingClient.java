package com.cartati.issuer.reconciliation;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.loadbalancer.DeferringLoadBalancerInterceptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.cartati.issuer.common.security.ServiceTokenInterceptor;

import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;

/**
 * Lecture des fichiers de compensation chez le switch (contrat switch.yaml, tag clearing), avec le jeton de service
 * de l'émetteur. Timeouts de connexion et de lecture ; Retry Resilience4j (instance {@code switch-clearing}) sur
 * les seules pannes du switch : ce sont des GET, sans effet de bord. 404 → {@link ClearingFileNotFoundException} ;
 * switch muet, injoignable, 5xx ou jeton refusé → {@link SwitchUnavailableException}.
 */
@Component
public class SwitchClearingClient {

    private static final String LB_SCHEME = "lb";

    private final RestClient client;
    private final Retry retry;

    public SwitchClearingClient(ReconciliationProperties properties,
                                ObjectProvider<RestClient.Builder> builders,
                                ObjectProvider<ServiceTokenInterceptor> serviceToken,
                                ObjectProvider<DeferringLoadBalancerInterceptor> loadBalancer,
                                RetryRegistry retries) {
        HttpClient http = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(properties.readTimeout());
        RestClient.Builder builder = builders.getObject().requestFactory(factory);
        serviceToken.ifAvailable(builder::requestInterceptor);
        URI uri = URI.create(properties.switchBaseUrl());
        if (LB_SCHEME.equals(uri.getScheme())) {
            // lb://switch-service : instance choisie dans Eureka par Spring Cloud LoadBalancer
            builder.requestInterceptor(loadBalancer.getObject()).baseUrl("http://" + uri.getAuthority());
        } else {
            builder.baseUrl(properties.switchBaseUrl());
        }
        this.client = builder.build();
        this.retry = retries.retry("switch-clearing");
    }

    /** Réponse de {@code GET /api/switch/clearing/files/{fileId}} (contrat : ClearingFile). */
    record ClearingFileView(UUID fileId, String issuerId, LocalDate businessDate, Integer sequence,
                            Instant periodStart, Instant periodEnd, Integer lineCount, Long captureTotal,
                            Long refundTotal, String checksum) {
    }

    /** Description du fichier : ce que le switch annonce (totaux de contrôle, empreinte). */
    public AnnouncedFile describe(UUID fileId) {
        ClearingFileView view = call(fileId, () -> client.get().uri("/api/switch/clearing/files/{id}", fileId)
                .accept(MediaType.APPLICATION_JSON).retrieve().body(ClearingFileView.class));
        if (view == null || view.fileId() == null || view.checksum() == null || view.periodStart() == null
                || view.periodEnd() == null || view.lineCount() == null || view.captureTotal() == null
                || view.refundTotal() == null || view.sequence() == null) {
            throw new SwitchUnavailableException("description du fichier " + fileId + " incomplète");
        }
        return new AnnouncedFile(view.fileId(), view.issuerId(), view.businessDate(), view.sequence(),
                view.periodStart(), view.periodEnd(), view.lineCount(), view.captureTotal(), view.refundTotal(),
                view.checksum());
    }

    /** Contenu CSV du fichier. */
    public String download(UUID fileId) {
        String content = call(fileId, () -> client.get().uri("/api/switch/clearing/files/{id}/content", fileId)
                .accept(MediaType.parseMediaType("text/csv"), MediaType.APPLICATION_PROBLEM_JSON)
                .retrieve().body(String.class));
        if (content == null) {
            throw new SwitchUnavailableException("contenu du fichier " + fileId + " vide");
        }
        return content;
    }

    private <T> T call(UUID fileId, Supplier<T> request) {
        return retry.executeSupplier(() -> {
            try {
                return request.get();
            } catch (RestClientResponseException e) {
                if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                    throw new ClearingFileNotFoundException(fileId);
                }
                throw new SwitchUnavailableException("HTTP " + e.getStatusCode().value());
            } catch (RestClientException e) {
                throw new SwitchUnavailableException(e.getClass().getSimpleName());
            } catch (IllegalArgumentException e) {
                // lb://switch-service sans instance enregistrée dans Eureka
                throw new SwitchUnavailableException(e.getMessage());
            }
        });
    }
}

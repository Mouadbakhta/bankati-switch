package com.cartati.issuer.reconciliation;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Réconciliation des fichiers de compensation (préfixe {@code cartati.issuer.reconciliation}).
 *
 * @param switchBaseUrl  switch qui produit les fichiers : {@code lb://switch-service} (Eureka) ou une URL directe
 *                       ({@code SWITCH_URL})
 * @param connectTimeout délai d'ouverture de la connexion vers le switch
 * @param readTimeout    délai de lecture d'une réponse du switch (un fichier peut être gros)
 * @param chunkSize      lignes chargées par transaction dans l'étape de chargement du job
 */
@ConfigurationProperties("cartati.issuer.reconciliation")
public record ReconciliationProperties(
        @DefaultValue("lb://switch-service") String switchBaseUrl,
        @DefaultValue("PT1S") Duration connectTimeout,
        @DefaultValue("PT10S") Duration readTimeout,
        @DefaultValue("500") int chunkSize
) {
}

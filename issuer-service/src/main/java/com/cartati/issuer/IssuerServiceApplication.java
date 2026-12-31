package com.cartati.issuer;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Banque émettrice (équipe C) : porteurs, comptes, cartes et décision d'autorisation.
 * Seul service de l'écosystème où le PAN existe en clair (en mémoire), chiffré AES-GCM au repos.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class IssuerServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(IssuerServiceApplication.class, args);
    }
}

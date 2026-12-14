package com.bankati.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Point d'entrée unique de CardFlow : toutes les requêtes des clients passent ici
 * et sont routées vers le bon service.
 *
 * Version 0 : aucune vérification d'identité n'est faite ici.
 * L'authentification est à intégrer par les équipes.
 */
@SpringBootApplication
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}

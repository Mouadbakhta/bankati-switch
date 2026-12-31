package com.cartati.issuer.config;

import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;

/**
 * Documentation OpenAPI : http://localhost:8085/swagger-ui.html (bouton « Authorize » : coller l'accessToken).
 * Le contrat de référence reste {@code cartati-socle/contracts/issuer.yaml} (épinglé dans contracts.version).
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(title = "CARTATI - Issuer Service", version = "0.1.0",
                description = "Banque émettrice : porteurs, comptes, cartes, autorisation"),
        security = @SecurityRequirement(name = "bearerAuth"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
public class OpenApiConfig {
}

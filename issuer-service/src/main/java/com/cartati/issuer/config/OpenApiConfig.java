package com.cartati.issuer.config;

import org.springframework.context.annotation.Configuration;

import com.cartati.issuer.common.security.ServiceCredentials;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;

/**
 * Documentation OpenAPI : http://localhost:8085/swagger-ui.html (bouton « Authorize » : JWT, ou identifiants du
 * switch pour les routes d'autorisation). La spec de référence est {@code contracts/issuer-service.yaml}.
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(title = "CARTATI - Issuer Service", version = "0.1.0",
                description = "Banque émettrice : porteurs, comptes, cartes, autorisation"),
        security = @SecurityRequirement(name = "bearerAuth"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@SecurityScheme(name = OpenApiConfig.CLIENT_ID, type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.HEADER,
        paramName = ServiceCredentials.CLIENT_ID_HEADER)
@SecurityScheme(name = OpenApiConfig.CLIENT_SECRET, type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.HEADER,
        paramName = ServiceCredentials.CLIENT_SECRET_HEADER)
public class OpenApiConfig {

    public static final String CLIENT_ID = "clientId";
    public static final String CLIENT_SECRET = "clientSecret";
}

package com.bankati.user.config;

import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;

/**
 * Documentation OpenAPI : http://localhost:8081/swagger-ui.html
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(title = "Bankati - User Service", version = "0.1.0",
                description = "Gestion des utilisateurs de la banque : clients, agents, administrateurs"))
public class OpenApiConfig {
}

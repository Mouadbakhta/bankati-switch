package com.cartati.issuer.common.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

import jakarta.servlet.DispatcherType;

/**
 * Sans session. Routes d'autorisation : réservées au switch, authentifié par ses en-têtes de service. Le reste : JWT
 * d'un utilisateur, sauf santé, Prometheus et Swagger ; le rôle précis est contrôlé par {@code @PreAuthorize}.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final String[] PUBLIC_PATHS = {"/actuator/health/**", "/actuator/prometheus", "/v3/api-docs/**",
            "/swagger-ui.html", "/swagger-ui/**"};
    private static final String SWITCH_PATHS = "/api/issuer/authorizations/**";

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityProblemHandler problems,
                                                   ServiceCredentials credentials) throws Exception {
        return http
                // Pas de cookie de session, donc pas de requête forgée possible
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        // Page d'erreur interne : la requête d'origine a déjà été contrôlée
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .requestMatchers(SWITCH_PATHS).hasAuthority(ClientCredentialsFilter.SWITCH_AUTHORITY)
                        .anyRequest().hasAnyRole(CartatiRoles.ADMIN, CartatiRoles.AGENT, CartatiRoles.CLIENT))
                .addFilterAfter(new ClientCredentialsFilter(credentials, problems),
                        BearerTokenAuthenticationFilter.class)
                .oauth2ResourceServer(server -> server
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(rolesConverter()))
                        .authenticationEntryPoint(problems)
                        .accessDeniedHandler(problems))
                .build();
    }

    private static JwtAuthenticationConverter rolesConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix(CartatiPrincipal.ROLE_PREFIX);
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}

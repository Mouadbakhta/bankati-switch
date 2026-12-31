package com.cartati.issuer.common.security;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Appelant authentifié : sujet du JWT validé et ses rôles. */
public record CartatiPrincipal(String subject, Set<String> authorities) {

    static final String ROLE_PREFIX = "ROLE_";

    /** Appelant de la requête en cours ; vide sans JWT validé. */
    public static Optional<CartatiPrincipal> current() {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt) {
            return Optional.of(new CartatiPrincipal(jwt.getName(), jwt.getAuthorities().stream()
                    .map(GrantedAuthority::getAuthority).collect(Collectors.toUnmodifiableSet())));
        }
        return Optional.empty();
    }

    public boolean hasRole(String role) {
        return authorities.contains(ROLE_PREFIX + role);
    }

    /** Identifiant de l'utilisateur ; vide pour un service, dont le sujet est un nom ({@code switch-service}). */
    public Optional<UUID> userId() {
        try {
            return Optional.of(UUID.fromString(subject));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}

package com.cartati.issuer.security;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import com.cartati.issuer.common.security.CartatiPrincipal;
import com.cartati.issuer.common.security.CartatiRoles;
import com.cartati.issuer.exception.UnauthenticatedException;

/**
 * Appelant de la requête, lu dans le JWT validé par le resource server (jamais dans un en-tête).
 * Les rôles d'entrée sont contrôlés par {@code @PreAuthorize} ; ici, les règles d'appartenance.
 */
@Component
public class CurrentCaller {

    public CartatiPrincipal require() {
        return CartatiPrincipal.current().orElseThrow(UnauthenticatedException::new);
    }

    /** Agent ou administrateur de la banque : accès à tous les porteurs. */
    public boolean isBackOffice() {
        CartatiPrincipal principal = require();
        return principal.hasRole(CartatiRoles.ADMIN) || principal.hasRole(CartatiRoles.AGENT);
    }

    /** Date d'émission (claim iat) du JWT de la requête, si présente. */
    public Optional<Instant> tokenIssuedAt() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return Optional.ofNullable(jwt.getToken().getIssuedAt());
        }
        return Optional.empty();
    }

    /** UUID de l'utilisateur ; null si le sujet du JWT n'est pas un UUID. */
    public UUID userIdOrNull() {
        return require().userId().orElse(null);
    }
}

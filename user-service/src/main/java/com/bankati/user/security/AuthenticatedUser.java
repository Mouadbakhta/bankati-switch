package com.bankati.user.security;

import java.util.Arrays;
import java.util.UUID;

import com.bankati.user.domain.Role;
import com.bankati.user.exception.ForbiddenOperationException;

/**
 * Utilisateur à l'origine de la requête.
 */
public record AuthenticatedUser(UUID id, Role role) {

    /**
     * Vérifie que l'utilisateur a l'un des rôles demandés, sinon refuse l'opération.
     */
    public void requireAnyRole(Role... allowed) {
        if (Arrays.stream(allowed).noneMatch(r -> r == role)) {
            throw new ForbiddenOperationException("Opération non autorisée pour le rôle " + role);
        }
    }
}

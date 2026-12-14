package com.bankati.user.dto;

import java.util.UUID;

import com.bankati.user.domain.Role;

/**
 * Réponse à une connexion réussie.
 *
 * Version 0 : aucun token n'est émis. L'appelant reçoit simplement l'identifiant
 * de l'utilisateur, qu'il renvoie ensuite dans l'en-tête X-User-Id.
 *
 * @param passwordChangeRequired si vrai, seul le changement de mot de passe est autorisé
 */
public record LoginResponse(
        UUID userId,
        Role role,
        boolean passwordChangeRequired
) {
}

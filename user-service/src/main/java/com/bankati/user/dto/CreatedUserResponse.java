package com.bankati.user.dto;

/**
 * Réponse à une création d'utilisateur.
 *
 * Dans un vrai système, le mot de passe provisoire serait envoyé par SMS
 * et jamais renvoyé par l'API. Ici il est renvoyé une seule fois pour
 * simuler cet envoi pendant les tests.
 */
public record CreatedUserResponse(
        UserResponse user,
        String temporaryPassword
) {
}

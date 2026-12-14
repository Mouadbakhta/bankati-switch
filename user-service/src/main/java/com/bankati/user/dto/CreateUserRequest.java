package com.bankati.user.dto;

import com.bankati.user.domain.Role;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Demande de création d'un utilisateur.
 * Le mot de passe n'en fait pas partie : il est généré par le serveur.
 */
public record CreateUserRequest(

        @NotBlank
        @Pattern(regexp = "^0[5-7][0-9]{8}$", message = "doit être un numéro de mobile marocain à 10 chiffres")
        String phoneNumber,

        @NotBlank
        @Size(max = 100)
        String firstName,

        @NotBlank
        @Size(max = 100)
        String lastName,

        @Email
        @Size(max = 150)
        String email,

        @NotBlank
        @Size(max = 20)
        String nationalId,

        @NotNull
        Role role
) {
}

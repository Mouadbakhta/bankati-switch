package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Ouverture de la relation bancaire d'un utilisateur existant de user-service (un compte courant vide est créé). */
public record CreateCardholderRequest(
        @NotNull UUID userId,
        @NotBlank @Size(max = 100) String firstName,
        @NotBlank @Size(max = 100) String lastName,
        @Pattern(regexp = "^0[5-7][0-9]{8}$", message = "numéro marocain à 10 chiffres attendu") String phoneNumber
) {
}

package com.cartati.issuer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Ajout d'une carte au portefeuille (contrat : WalletProvisioningRequest). */
public record WalletProvisioningRequest(
        @NotBlank @Size(max = 128) String deviceId
) {
}

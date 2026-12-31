package com.cartati.issuer.dto;

import java.util.UUID;

import com.cartati.issuer.domain.VirtualUsage;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Carte virtuelle temporaire, générée depuis l'application porteur.
 *
 * @param fundingAccountId compte courant du porteur débité par la carte (et crédité de ses remboursements)
 * @param maxAmount        montant maximum cumulé sur la vie de la carte, en centimes
 * @param usage            SINGLE_USE ou DURATION
 * @param validityMinutes  durée de validité ; absente : défaut de la banque (4 h), au plus 24 h
 * @param merchantId       commerçant unique autorisé (facultatif)
 */
public record IssueVirtualCardRequest(
        @NotNull UUID fundingAccountId,
        @NotNull @Positive Long maxAmount,
        @NotNull VirtualUsage usage,
        @Positive Integer validityMinutes,
        @Size(max = 64) String merchantId
) {
}

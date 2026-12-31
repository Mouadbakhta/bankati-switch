package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.domain.AccountStatus;
import com.cartati.issuer.domain.AccountType;
import com.cartati.issuer.domain.KycLevel;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Soldes en centimes (règle CARTATI : long dans le JSON). {@code kycLevel} et {@code maxBalance} (plafond de
 * solde) : prépayée seulement, null sinon.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AccountResponse(
        UUID id,
        UUID cardholderId,
        AccountType type,
        AccountStatus status,
        String currency,
        long available,
        long held,
        KycLevel kycLevel,
        Long maxBalance,
        Instant createdAt
) {
}

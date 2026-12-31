package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.domain.LedgerEntryType;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record LedgerEntryResponse(
        UUID id,
        LedgerEntryType type,
        long amount,
        UUID operationId,
        UUID transactionId,
        Instant createdAt
) {
}

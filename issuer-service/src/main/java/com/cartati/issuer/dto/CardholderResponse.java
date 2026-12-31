package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CardholderResponse(
        UUID id,
        UUID userId,
        String firstName,
        String lastName,
        String phoneNumber,
        List<AccountResponse> accounts,
        Instant createdAt
) {
}

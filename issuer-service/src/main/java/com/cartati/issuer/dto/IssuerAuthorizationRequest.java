package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.domain.Channel;
import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Demande d'autorisation du switch (contrat : IssuerAuthorizationRequest). Montant en centimes ({@code Long} :
 * {@code 12.5} est refusé, 400 MALFORMED_REQUEST). Devise unique MAD (défaut).
 */
public record IssuerAuthorizationRequest(
        @NotNull UUID transactionId,
        @NotNull @Positive Long amount,
        @Pattern(regexp = "MAD") String currency,
        @NotNull Channel channel,
        @NotBlank @Size(max = 64) String merchantId,
        @Size(max = 120) String merchantName,
        @Pattern(regexp = "^[A-Z]{2}$") String merchantCountry,
        @NotNull @Valid CardData card,
        Boolean tokenized,
        @NotNull Instant requestedAt
) {

    public String currencyOrDefault() {
        return currency == null ? "MAD" : currency;
    }

    /** Contrat : le CVV est obligatoire en ECOMMERCE et POS (pas en WALLET, paiement tokenisé). */
    @JsonIgnore
    @AssertTrue(message = "le CVV est obligatoire pour ce canal")
    public boolean isCvvPresentWhenRequired() {
        return channel == null || card == null || !channel.requiresCvv() || card.cvv() != null;
    }
}

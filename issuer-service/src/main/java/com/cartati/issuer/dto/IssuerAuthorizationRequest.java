package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.web.HasTransactionId;
import com.cartati.issuer.domain.Channel;
import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * Demande d'autorisation du switch (contrat ABC, section 6.1). Montant en centimes. {@code card} pour POS et
 * ECOMMERCE, {@code cardRef} pour WALLET, jamais les deux.
 */
public record IssuerAuthorizationRequest(
        @NotNull UUID transactionId,
        @NotNull Channel channel,
        @NotNull @Positive Long amount,
        @NotNull @Pattern(regexp = "MAD") String currency,
        @NotNull @Valid MerchantData merchant,
        @Valid CardData card,
        @Pattern(regexp = "^cr_[0-9a-f]{8,61}$") String cardRef,
        String issuerId,
        @NotNull Instant requestedAt
) implements HasTransactionId {

    @JsonIgnore
    @AssertTrue(message = "exactement un moyen de paiement : card pour POS et ECOMMERCE, cardRef pour WALLET")
    public boolean isPaymentMeansConsistent() {
        if (channel == null) {
            return true;
        }
        return channel == Channel.WALLET ? cardRef != null && card == null : card != null && cardRef == null;
    }

    @JsonIgnore
    @AssertTrue(message = "le CVV est obligatoire en ECOMMERCE")
    public boolean isCvvPresentWhenRequired() {
        return channel == null || !channel.requiresCvv() || card == null || card.cvv() != null;
    }
}

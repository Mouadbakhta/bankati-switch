package com.cartati.issuer.event;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.kafka.CartatiEvent;
import com.cartati.issuer.domain.ReversalReason;

/** Message du topic {@code payment.reversal}, publié par le switch (contrat events.yaml). */
public record PaymentReversalRequested(
        UUID eventId,
        String eventType,
        UUID transactionId,
        String issuerId,
        String acquirerId,
        String merchantId,
        ReversalReason reason,
        Long amount,
        String currency,
        Integer attempt,
        Instant requestedAt,
        Instant occurredAt
) implements CartatiEvent {

    public static final String TYPE = "PaymentReversalRequested";

    /** Champs obligatoires du contrat présents (sinon le message part en DLT). */
    public boolean hasRequiredFields() {
        return eventId != null && TYPE.equals(eventType) && transactionId != null && issuerId != null && reason != null;
    }
}

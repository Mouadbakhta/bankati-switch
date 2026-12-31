package com.cartati.issuer.event;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.kafka.CartatiEvent;
import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Message du topic {@code payment.status} publié par l'émetteur ({@code source: ISSUER}) : accusé d'un reversal,
 * lu par le switch. Champs absents omis (le contrat refuse les {@code null}).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentStatusChanged(
        UUID eventId,
        String eventType,
        UUID transactionId,
        EventSource source,
        TransactionStatus status,
        RefusalCode refusalCode,
        ReversalResult reversalResult,
        String issuerId,
        Long amount,
        String currency,
        Instant occurredAt
) implements CartatiEvent {

    public static final String TYPE = "PaymentStatusChanged";
}

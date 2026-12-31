package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.event.ReversalResult;

/** Réponse de {@code POST /api/issuer/reversals} (contrat ReversalResponse). */
public record ReversalResponse(UUID transactionId, ReversalResult result, TransactionStatus status, Instant processedAt) {
}

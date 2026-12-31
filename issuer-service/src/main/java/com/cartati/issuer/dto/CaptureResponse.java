package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.common.transaction.TransactionStatus;

/** Réponse de {@code POST /api/issuer/captures} (contrat CaptureResponse). Montant en centimes. */
public record CaptureResponse(UUID transactionId, TransactionStatus status, long capturedAmount, Instant capturedAt) {
}

package com.cartati.issuer.reconciliation;

import java.time.Instant;
import java.util.UUID;

/** Ligne D d'un fichier de compensation (PAN masqué uniquement). */
public record ClearingFileLine(
        ClearingLineType lineType,
        UUID transactionId,
        UUID refundId,
        String merchantId,
        String maskedPan,
        long amount,
        Instant occurredAt
) {

    /** Clé de rapprochement : transactionId pour une capture, refundId pour un remboursement. */
    public UUID operationId() {
        return lineType == ClearingLineType.REFUND ? refundId : transactionId;
    }
}

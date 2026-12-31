package com.cartati.issuer.reconciliation;

import java.util.UUID;

/** Écart d'une réconciliation (contrat issuer.yaml : Discrepancy). Montant absent du côté où l'opération manque. */
public record Discrepancy(
        DiscrepancyType type,
        ClearingLineType lineType,
        UUID transactionId,
        UUID refundId,
        String maskedPan,
        String merchantId,
        Long fileAmount,
        Long issuerAmount
) {
}

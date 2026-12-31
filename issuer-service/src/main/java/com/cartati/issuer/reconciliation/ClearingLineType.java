package com.cartati.issuer.reconciliation;

/** Type d'une ligne D du fichier de compensation : capture (clé transactionId) ou remboursement (clé refundId). */
public enum ClearingLineType {
    CAPTURE,
    REFUND
}

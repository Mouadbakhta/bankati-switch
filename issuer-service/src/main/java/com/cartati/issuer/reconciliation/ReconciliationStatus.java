package com.cartati.issuer.reconciliation;

/** RUNNING pendant le job (jamais exposé), COMPLETED, ou INVALID_FILE (empreinte ou totaux faux, rien rapproché). */
public enum ReconciliationStatus {
    RUNNING,
    COMPLETED,
    INVALID_FILE
}

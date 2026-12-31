package com.cartati.issuer.reconciliation;

import java.util.UUID;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code RECONCILIATION_EN_COURS} : le même fichier est en cours de réconciliation (Kafka et console en même temps). */
public class ReconciliationInProgressException extends BusinessException {

    public ReconciliationInProgressException(UUID fileId) {
        super("RECONCILIATION_EN_COURS", HttpStatus.CONFLICT, "Réconciliation du fichier " + fileId + " déjà en cours");
    }
}

package com.cartati.issuer.reconciliation;

import java.util.UUID;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 404 {@code RECONCILIATION_INCONNUE}. */
public class ReconciliationNotFoundException extends BusinessException {

    public ReconciliationNotFoundException(UUID id) {
        super("RECONCILIATION_INCONNUE", HttpStatus.NOT_FOUND, "Réconciliation inconnue : " + id);
    }
}

package com.cartati.issuer.reconciliation;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 500 {@code RECONCILIATION_ECHOUEE} : le job a échoué ; rien n'est gardé, la réconciliation peut être relancée. */
public class ReconciliationFailedException extends BusinessException {

    public ReconciliationFailedException(String reason) {
        super("RECONCILIATION_ECHOUEE", HttpStatus.INTERNAL_SERVER_ERROR, "Réconciliation en échec : " + reason);
    }
}

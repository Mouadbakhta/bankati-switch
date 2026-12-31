package com.cartati.issuer.reconciliation;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 503 {@code SWITCH_INDISPONIBLE} : le switch ne répond pas (rien n'est inscrit, la demande peut être refaite). */
public class SwitchUnavailableException extends BusinessException {

    public SwitchUnavailableException(String reason) {
        super("SWITCH_INDISPONIBLE", HttpStatus.SERVICE_UNAVAILABLE, "Switch injoignable : " + reason);
    }
}

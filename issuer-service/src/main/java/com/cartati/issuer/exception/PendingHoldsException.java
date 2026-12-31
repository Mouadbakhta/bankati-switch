package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code PROVISIONS_EN_COURS} : des autorisations non capturées bloquent encore une partie du solde. */
public class PendingHoldsException extends BusinessException {

    public PendingHoldsException() {
        super("PROVISIONS_EN_COURS", HttpStatus.CONFLICT,
                "Des autorisations sont en cours sur cette carte : clôture possible après leur capture ou annulation");
    }
}

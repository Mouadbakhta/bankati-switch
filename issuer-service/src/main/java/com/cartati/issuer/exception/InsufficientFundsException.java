package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 422 {@code SOLDE_INSUFFISANT} : le compte qui finance l'opération (une recharge) n'a pas assez de disponible. */
public class InsufficientFundsException extends BusinessException {

    public InsufficientFundsException() {
        super("SOLDE_INSUFFISANT", HttpStatus.UNPROCESSABLE_ENTITY, "Solde disponible insuffisant sur le compte source");
    }
}

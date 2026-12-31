package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code OPERATION_NON_SUPPORTEE} : opération qui n'existe pas pour ce produit (recharger une classique...). */
public class UnsupportedCardOperationException extends BusinessException {

    public UnsupportedCardOperationException(String message) {
        super("OPERATION_NON_SUPPORTEE", HttpStatus.CONFLICT, message);
    }
}

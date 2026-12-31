package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 400 {@code INVALID_AMOUNT} : la capture est totale, son montant est celui de l'autorisation. */
public class InvalidAmountException extends BusinessException {

    public InvalidAmountException(String detail) {
        super("INVALID_AMOUNT", HttpStatus.BAD_REQUEST, detail);
    }
}

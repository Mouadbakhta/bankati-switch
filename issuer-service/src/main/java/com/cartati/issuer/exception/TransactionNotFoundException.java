package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 404 {@code TRANSACTION_NOT_FOUND}. */
public class TransactionNotFoundException extends BusinessException {

    public TransactionNotFoundException() {
        super("TRANSACTION_NOT_FOUND", HttpStatus.NOT_FOUND, "Transaction inconnue");
    }
}

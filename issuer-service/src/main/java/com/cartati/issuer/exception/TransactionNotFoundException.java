package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 404 {@code TRANSACTION_INCONNUE} (contrat issuer.yaml). */
public class TransactionNotFoundException extends BusinessException {

    public TransactionNotFoundException() {
        super("TRANSACTION_INCONNUE", HttpStatus.NOT_FOUND, "Transaction inconnue");
    }
}

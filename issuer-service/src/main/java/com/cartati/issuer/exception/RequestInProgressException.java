package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code REQUEST_IN_PROGRESS} : la première demande avec cette clé n'est pas terminée. */
public class RequestInProgressException extends BusinessException {

    public RequestInProgressException() {
        super("REQUEST_IN_PROGRESS", HttpStatus.CONFLICT, "La première demande avec cette clé est encore en cours");
    }

    @Override
    public Integer getRetryAfterSeconds() {
        return 1;
    }
}

package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 422 {@code PLAFONDS_INVALIDES}. */
public class InvalidLimitsException extends BusinessException {

    public InvalidLimitsException(String message) {
        super("PLAFONDS_INVALIDES", HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}

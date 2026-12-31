package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 400 {@code IDEMPOTENCY_KEY_MISSING}. */
public class IdempotencyKeyMissingException extends BusinessException {

    public IdempotencyKeyMissingException() {
        super("IDEMPOTENCY_KEY_MISSING", HttpStatus.BAD_REQUEST, "L'en-tête Idempotency-Key est obligatoire");
    }
}

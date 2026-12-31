package com.cartati.issuer.common.error;

import org.springframework.http.HttpStatus;

/** 400 {@code INVALID_REQUEST} : demande incohérente (en-tête et corps différents, autre émetteur...). */
public class InvalidRequestException extends BusinessException {

    public InvalidRequestException(String detail) {
        super("INVALID_REQUEST", HttpStatus.BAD_REQUEST, detail);
    }
}

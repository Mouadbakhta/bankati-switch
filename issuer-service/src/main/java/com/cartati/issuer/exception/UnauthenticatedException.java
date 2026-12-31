package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** UNAUTHORIZED `UNAUTHENTICATED`. */
public class UnauthenticatedException extends BusinessException {

    public UnauthenticatedException() {
        super("UNAUTHENTICATED", HttpStatus.UNAUTHORIZED, "Authentification requise");
    }
}

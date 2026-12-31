package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code MODIFICATION_CONCURRENTE} : la ressource a changé entre la lecture et l'écriture (@Version). */
public class ConcurrentModificationException extends BusinessException {

    public ConcurrentModificationException(Throwable cause) {
        super("MODIFICATION_CONCURRENTE", HttpStatus.CONFLICT,
                "La ressource a été modifiée en même temps par une autre requête : recharger puis réessayer", cause);
    }
}

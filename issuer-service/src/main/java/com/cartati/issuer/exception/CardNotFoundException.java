package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 404 {@code CARTE_INCONNUE} (routes du porteur). */
public class CardNotFoundException extends BusinessException {

    public CardNotFoundException() {
        super("CARTE_INCONNUE", HttpStatus.NOT_FOUND, "Carte inconnue");
    }
}

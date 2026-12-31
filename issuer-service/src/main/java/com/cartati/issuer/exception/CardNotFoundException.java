package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 404 {@code CARTE_INCONNUE} (même code que le contrat issuer.yaml). */
public class CardNotFoundException extends BusinessException {

    public CardNotFoundException() {
        super("CARTE_INCONNUE", HttpStatus.NOT_FOUND, "Carte inconnue");
    }
}

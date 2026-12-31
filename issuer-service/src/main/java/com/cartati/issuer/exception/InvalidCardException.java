package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 400 {@code INVALID_CARD} : PAN ou cardRef inconnus de la banque, dans une demande du switch. */
public class InvalidCardException extends BusinessException {

    public InvalidCardException() {
        super("INVALID_CARD", HttpStatus.BAD_REQUEST, "Carte inconnue ou données de carte invalides");
    }
}

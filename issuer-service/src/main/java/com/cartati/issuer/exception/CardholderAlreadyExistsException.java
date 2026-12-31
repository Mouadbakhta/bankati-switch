package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** CONFLICT `PORTEUR_EXISTANT`. */
public class CardholderAlreadyExistsException extends BusinessException {

    public CardholderAlreadyExistsException() {
        super("PORTEUR_EXISTANT", HttpStatus.CONFLICT, "Cet utilisateur est déjà client de la banque");
    }
}

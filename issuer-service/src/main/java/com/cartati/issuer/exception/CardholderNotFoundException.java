package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** NOT_FOUND `PORTEUR_INCONNU`. */
public class CardholderNotFoundException extends BusinessException {

    public CardholderNotFoundException() {
        super("PORTEUR_INCONNU", HttpStatus.NOT_FOUND, "Porteur inconnu");
    }
}

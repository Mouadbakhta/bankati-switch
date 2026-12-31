package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code CARTE_INACTIVE} : carte bloquée, expirée ou déjà consommée, l'opération demandée est impossible. */
public class CardInactiveException extends BusinessException {

    public CardInactiveException(String reason) {
        super("CARTE_INACTIVE", HttpStatus.CONFLICT, reason);
    }
}

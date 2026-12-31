package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 422 {@code MONTANT_SUPERIEUR_AUTORISE} : capture d'un montant supérieur au montant autorisé. */
public class AmountAboveAuthorizedException extends BusinessException {

    public AmountAboveAuthorizedException(String detail) {
        super("MONTANT_SUPERIEUR_AUTORISE", HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }
}

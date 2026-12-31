package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** NOT_FOUND `COMPTE_INCONNU`. */
public class AccountNotFoundException extends BusinessException {

    public AccountNotFoundException() {
        super("COMPTE_INCONNU", HttpStatus.NOT_FOUND, "Compte inconnu");
    }
}

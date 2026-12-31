package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/**
 * 422 {@code COMPTE_INVALIDE} : le compte désigné ne convient pas à l'opération (pas un compte courant ouvert du
 * même porteur, versement sur une prépayée...).
 */
public class InvalidAccountException extends BusinessException {

    public InvalidAccountException(String message) {
        super("COMPTE_INVALIDE", HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}

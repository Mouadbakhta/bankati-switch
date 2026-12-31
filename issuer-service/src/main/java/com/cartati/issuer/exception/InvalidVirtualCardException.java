package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 422 {@code CARTE_VIRTUELLE_INVALIDE} : durée de validité ou montant maximum hors des bornes de la banque. */
public class InvalidVirtualCardException extends BusinessException {

    public InvalidVirtualCardException(String message) {
        super("CARTE_VIRTUELLE_INVALIDE", HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}

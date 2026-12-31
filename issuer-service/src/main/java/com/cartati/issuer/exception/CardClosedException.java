package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code CARTE_CLOSE} : la carte (ou son compte prépayé) est clôturée, plus aucune opération possible. */
public class CardClosedException extends BusinessException {

    public CardClosedException() {
        super("CARTE_CLOSE", HttpStatus.CONFLICT, "Carte clôturée : plus aucune opération n'est possible");
    }
}

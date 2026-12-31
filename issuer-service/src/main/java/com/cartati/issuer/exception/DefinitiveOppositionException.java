package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code OPPOSITION_DEFINITIVE} : une carte perdue ou volée ne se débloque pas (émettre une nouvelle carte). */
public class DefinitiveOppositionException extends BusinessException {

    public DefinitiveOppositionException() {
        super("OPPOSITION_DEFINITIVE", HttpStatus.CONFLICT,
                "Carte en opposition définitive (perte ou vol) : elle ne peut pas être débloquée");
    }
}

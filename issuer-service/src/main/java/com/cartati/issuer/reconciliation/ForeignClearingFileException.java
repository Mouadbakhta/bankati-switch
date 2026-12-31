package com.cartati.issuer.reconciliation;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 422 {@code FICHIER_INVALIDE} : fichier de compensation d'un autre émetteur. */
public class ForeignClearingFileException extends BusinessException {

    public ForeignClearingFileException(String issuerId) {
        super("FICHIER_INVALIDE", HttpStatus.UNPROCESSABLE_ENTITY, "Fichier de compensation de l'émetteur " + issuerId + ", pas de cette banque");
    }
}

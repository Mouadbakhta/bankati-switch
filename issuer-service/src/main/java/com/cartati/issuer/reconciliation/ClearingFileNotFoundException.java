package com.cartati.issuer.reconciliation;

import java.util.UUID;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 404 {@code FICHIER_INCONNU} : le switch ne connaît pas ce fichier de compensation (ou il n'est pas prêt). */
public class ClearingFileNotFoundException extends BusinessException {

    public ClearingFileNotFoundException(UUID fileId) {
        super("FICHIER_INCONNU", HttpStatus.NOT_FOUND, "Fichier de compensation inconnu du switch : " + fileId);
    }
}

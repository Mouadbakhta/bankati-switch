package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/**
 * 403 {@code REAUTHENTIFICATION_REQUISE} : afficher le PAN complet exige un jeton tout juste émis (le porteur
 * vient de ressaisir son mot de passe), pas un jeton de session ancien qui aurait pu être volé.
 */
public class ReauthenticationRequiredException extends BusinessException {

    public ReauthenticationRequiredException() {
        super("REAUTHENTIFICATION_REQUISE", HttpStatus.FORBIDDEN,
                "Ressaisissez votre mot de passe pour afficher le numéro complet de la carte");
    }
}

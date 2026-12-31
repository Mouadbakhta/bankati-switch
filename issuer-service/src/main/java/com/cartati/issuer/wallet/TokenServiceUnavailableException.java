package com.cartati.issuer.wallet;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 503 {@code TOKEN_SERVICE_INDISPONIBLE} : token-service muet, injoignable, en erreur, ou circuit ouvert. */
public class TokenServiceUnavailableException extends BusinessException {

    public TokenServiceUnavailableException(String cause) {
        super("TOKEN_SERVICE_INDISPONIBLE", HttpStatus.SERVICE_UNAVAILABLE,
                "Le portefeuille est momentanément indisponible, réessayez plus tard (" + cause + ")");
    }
}

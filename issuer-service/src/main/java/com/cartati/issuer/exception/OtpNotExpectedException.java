package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code OTP_NON_ATTENDU} : aucune vérification OTP en attente pour cette transaction (contrat issuer.yaml). */
public class OtpNotExpectedException extends BusinessException {

    public OtpNotExpectedException() {
        super("OTP_NON_ATTENDU", HttpStatus.CONFLICT, "Aucun OTP n'est attendu pour cette transaction");
    }
}

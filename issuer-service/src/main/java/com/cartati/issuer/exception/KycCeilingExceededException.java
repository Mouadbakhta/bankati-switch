package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 422 {@code PLAFOND_KYC_DEPASSE} : le solde de la prépayée dépasserait le plafond de son niveau KYC. */
public class KycCeilingExceededException extends BusinessException {

    public KycCeilingExceededException(String message) {
        super("PLAFOND_KYC_DEPASSE", HttpStatus.UNPROCESSABLE_ENTITY, message);
    }
}

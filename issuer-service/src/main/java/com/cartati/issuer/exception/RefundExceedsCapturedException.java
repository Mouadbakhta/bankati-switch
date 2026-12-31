package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 422 {@code REMBOURSEMENT_EXCESSIF} : la somme des remboursements dépasserait le montant capturé. */
public class RefundExceedsCapturedException extends BusinessException {

    public RefundExceedsCapturedException(String detail) {
        super("REMBOURSEMENT_EXCESSIF", HttpStatus.UNPROCESSABLE_ENTITY, detail);
    }
}

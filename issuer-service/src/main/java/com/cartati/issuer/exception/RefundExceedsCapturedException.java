package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code REFUND_EXCEEDS_REMAINING} : la somme des remboursements dépasserait le montant capturé. */
public class RefundExceedsCapturedException extends BusinessException {

    public RefundExceedsCapturedException(String detail) {
        super("REFUND_EXCEEDS_REMAINING", HttpStatus.CONFLICT, detail);
    }
}

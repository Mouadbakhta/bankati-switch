package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/**
 * 400 {@code VALIDATION_ERROR} : l'en-tête {@code X-Transaction-Id} ou {@code Idempotency-Key} ne désigne pas le
 * {@code transactionId} du corps. Le transactionId doit être transmis inchangé de A jusqu'à C.
 */
public class TransactionIdMismatchException extends BusinessException {

    public TransactionIdMismatchException(String header) {
        super("VALIDATION_ERROR", HttpStatus.BAD_REQUEST,
                "L'en-tête " + header + " doit être égal au transactionId du corps");
    }
}

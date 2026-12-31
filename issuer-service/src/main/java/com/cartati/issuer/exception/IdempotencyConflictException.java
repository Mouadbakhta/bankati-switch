package com.cartati.issuer.exception;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code IDEMPOTENCY_KEY_REUSED} : même clé d'idempotence, mais requête différente (montant, compte...). */
public class IdempotencyConflictException extends BusinessException {

    public IdempotencyConflictException() {
        super("IDEMPOTENCY_KEY_REUSED", HttpStatus.CONFLICT,
                "Cette clé d'idempotence a déjà servi pour une demande différente");
    }
}

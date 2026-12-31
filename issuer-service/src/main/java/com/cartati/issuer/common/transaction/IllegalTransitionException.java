package com.cartati.issuer.common.transaction;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code ILLEGAL_TRANSITION} : le statut actuel de la transaction ne permet pas l'opération. */
public class IllegalTransitionException extends BusinessException {

    public IllegalTransitionException(TransactionStatus from, TransactionStatus to) {
        this("Transition interdite : " + from + " → " + to);
    }

    public IllegalTransitionException(String detail) {
        super("ILLEGAL_TRANSITION", HttpStatus.CONFLICT, detail);
    }
}

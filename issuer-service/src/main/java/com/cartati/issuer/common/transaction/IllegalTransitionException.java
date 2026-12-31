package com.cartati.issuer.common.transaction;

import org.springframework.http.HttpStatus;

import com.cartati.issuer.common.error.BusinessException;

/** 409 {@code TRANSITION_INTERDITE} : le statut actuel de la transaction ne permet pas l'opération. */
public class IllegalTransitionException extends BusinessException {

    public IllegalTransitionException(TransactionStatus from, TransactionStatus to) {
        super("TRANSITION_INTERDITE", HttpStatus.CONFLICT, "Transition interdite : " + from + " → " + to);
    }
}

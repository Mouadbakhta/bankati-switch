package com.bankati.user.exception;

import org.springframework.http.HttpStatus;

public class AccountBlockedException extends BusinessException {

    public AccountBlockedException() {
        super("ACCOUNT_BLOCKED", HttpStatus.FORBIDDEN, "Ce compte est bloqué");
    }
}

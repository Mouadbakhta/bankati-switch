package com.bankati.user.exception;

import org.springframework.http.HttpStatus;

public class InvalidPasswordChangeException extends BusinessException {

    public InvalidPasswordChangeException(String message) {
        super("INVALID_PASSWORD_CHANGE", HttpStatus.BAD_REQUEST, message);
    }
}

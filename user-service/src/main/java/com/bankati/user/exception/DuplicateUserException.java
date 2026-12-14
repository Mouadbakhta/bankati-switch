package com.bankati.user.exception;

import org.springframework.http.HttpStatus;

public class DuplicateUserException extends BusinessException {

    public DuplicateUserException(String field) {
        super("USER_ALREADY_EXISTS", HttpStatus.CONFLICT, "Un utilisateur existe déjà avec ce " + field);
    }
}

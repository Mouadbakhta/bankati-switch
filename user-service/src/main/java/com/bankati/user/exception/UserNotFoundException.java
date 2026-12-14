package com.bankati.user.exception;

import org.springframework.http.HttpStatus;

public class UserNotFoundException extends BusinessException {

    public UserNotFoundException(Object id) {
        super("USER_NOT_FOUND", HttpStatus.NOT_FOUND, "Utilisateur introuvable : " + id);
    }
}

package com.bankati.user.exception;

import org.springframework.http.HttpStatus;

public class PasswordChangeRequiredException extends BusinessException {

    public PasswordChangeRequiredException() {
        super("PASSWORD_CHANGE_REQUIRED", HttpStatus.FORBIDDEN, "Le mot de passe provisoire doit être changé avant toute autre opération");
    }
}

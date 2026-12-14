package com.bankati.user.exception;

import org.springframework.http.HttpStatus;

public class UnauthenticatedException extends BusinessException {

    public UnauthenticatedException() {
        super("UNAUTHENTICATED", HttpStatus.UNAUTHORIZED, "Utilisateur non identifié");
    }
}

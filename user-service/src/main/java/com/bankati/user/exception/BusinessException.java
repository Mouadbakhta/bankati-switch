package com.bankati.user.exception;

import org.springframework.http.HttpStatus;

/**
 * Erreur métier attendue. Chaque sous-classe porte un code stable
 * (utilisé par les autres équipes et le frontend) et un statut HTTP.
 */
public abstract class BusinessException extends RuntimeException {

    private final String code;
    private final HttpStatus status;

    protected BusinessException(String code, HttpStatus status, String message) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }
}

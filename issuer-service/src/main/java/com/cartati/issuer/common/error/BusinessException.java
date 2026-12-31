package com.cartati.issuer.common.error;

import org.springframework.http.HttpStatus;

/** Erreur métier : code stable (les clients s'appuient dessus), statut HTTP et message pour l'utilisateur. */
public abstract class BusinessException extends RuntimeException {

    private static final int UNAVAILABLE_RETRY_SECONDS = 5;

    private final String code;
    private final HttpStatus status;

    protected BusinessException(String code, HttpStatus status, String message) {
        this(code, status, message, null);
    }

    protected BusinessException(String code, HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.status = status;
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    /** Valeur de l'en-tête {@code Retry-After} ; null : pas d'en-tête. */
    public Integer getRetryAfterSeconds() {
        return status == HttpStatus.SERVICE_UNAVAILABLE ? UNAVAILABLE_RETRY_SECONDS : null;
    }
}

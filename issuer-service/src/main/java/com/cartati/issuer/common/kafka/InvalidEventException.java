package com.cartati.issuer.common.kafka;

/** Message qu'aucune reprise ne rendra traitable : il part directement en DLT. */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message) {
        super(message);
    }

    public InvalidEventException(String message, Throwable cause) {
        super(message, cause);
    }
}

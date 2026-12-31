package com.cartati.issuer.exception;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.cartati.issuer.common.error.CartatiExceptionHandler;

/**
 * Toutes les erreurs deviennent un ProblemDetail avec un {@code code} stable (voir CartatiExceptionHandler) :
 * sous-classes de BusinessException, VALIDATION_ERROR, MALFORMED_REQUEST (ex. montant décimal), INTERNAL_ERROR.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends CartatiExceptionHandler {

    /** Conflit de verrouillage optimiste (@Version) : 409, pas 500. */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleOptimisticLock(OptimisticLockingFailureException ex) {
        return handleBusiness(new ConcurrentModificationException(ex));
    }
}

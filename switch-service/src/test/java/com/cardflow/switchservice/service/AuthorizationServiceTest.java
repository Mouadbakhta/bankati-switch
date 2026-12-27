package com.cardflow.switchservice.service;

import com.cardflow.switchservice.exception.ApiException;
import com.cardflow.switchservice.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthorizationServiceTest {
    @Test
    void doesNotInventAResultBeforeIssuerRoutingIsImplemented() {
        ApiException error = assertThrows(ApiException.class,
                () -> new AuthorizationService().authorize(null));
        assertThat(error.code()).isEqualTo(ErrorCode.INTERNAL_ERROR);
        assertThat(error.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}

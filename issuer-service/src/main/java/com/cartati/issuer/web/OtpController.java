package com.cartati.issuer.web;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.issuer.common.web.TransactionContext;
import com.cartati.issuer.dto.IssuerAuthorizationResponse;
import com.cartati.issuer.dto.OtpChallengeRequest;
import com.cartati.issuer.dto.OtpChallengeResponse;
import com.cartati.issuer.dto.OtpVerifyRequest;
import com.cartati.issuer.service.AuthorizationService;
import com.cartati.issuer.service.OtpService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** 3D Secure simplifié, appelé par le switch (jeton de service) pour le compte de l'acquéreur. */
@RestController
@RequestMapping("/api/issuer/otp")
@Tag(name = "OTP")
public class OtpController {

    private final OtpService otpService;

    public OtpController(OtpService otpService) {
        this.otpService = otpService;
    }

    @PostMapping("/challenge")
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "(Ré)envoyer un OTP : nouveau code, l'ancien est invalidé, les essais restants sont conservés")
    public ResponseEntity<OtpChallengeResponse> challenge(
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @Valid @RequestBody OtpChallengeRequest request) {
        AuthorizationController.requireSameId(transactionIdHeader, TransactionContext.HEADER, request.transactionId());
        try (TransactionContext.Scope ignored = TransactionContext.open(request.transactionId())) {
            return Replay.respond(otpService.resend(request.transactionId()), false, request.transactionId());
        }
    }

    @PostMapping("/verify")
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Vérifier l'OTP et finaliser l'autorisation (idempotent une fois décidée)")
    public ResponseEntity<IssuerAuthorizationResponse> verify(
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @Valid @RequestBody OtpVerifyRequest request) {
        AuthorizationController.requireSameId(transactionIdHeader, TransactionContext.HEADER, request.transactionId());
        try (TransactionContext.Scope ignored = TransactionContext.open(request.transactionId())) {
            AuthorizationService.Result result = otpService.verify(request);
            return Replay.respond(result.response(), result.replayed(), request.transactionId());
        }
    }
}

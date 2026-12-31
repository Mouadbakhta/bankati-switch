package com.cartati.issuer.web;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.issuer.common.web.TransactionContext;
import com.cartati.issuer.dto.CaptureRequest;
import com.cartati.issuer.dto.CaptureResponse;
import com.cartati.issuer.service.CaptureService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/** Capture demandée par le switch (jeton de service). Rejeu : même corps + {@code Idempotent-Replayed: true}. */
@RestController
@RequestMapping("/api/issuer/captures")
@Tag(name = "Captures")
public class CaptureController {

    private final CaptureService captures;

    public CaptureController(CaptureService captures) {
        this.captures = captures;
    }

    @PostMapping
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Capturer une autorisation (débit définitif, reliquat libéré ; idempotent sur transactionId)")
    public ResponseEntity<CaptureResponse> capture(
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @RequestHeader(value = AuthorizationController.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody CaptureRequest request) {
        AuthorizationController.requireSameId(transactionIdHeader, TransactionContext.HEADER, request.transactionId());
        AuthorizationController.requireSameId(idempotencyKey, AuthorizationController.IDEMPOTENCY_KEY,
                request.transactionId());
        try (TransactionContext.Scope ignored = TransactionContext.open(request.transactionId())) {
            CaptureService.Result result = captures.capture(request.transactionId(), request.amount());
            return Replay.respond(result.response(), result.replayed(), request.transactionId());
        }
    }
}

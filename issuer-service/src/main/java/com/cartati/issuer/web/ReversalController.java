package com.cartati.issuer.web;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.issuer.common.web.TransactionContext;
import com.cartati.issuer.dto.ReversalRequest;
import com.cartati.issuer.dto.ReversalResponse;
import com.cartati.issuer.service.ReversalService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Voie HTTP du reversal (synchrone : annulation commerçant, secours si Kafka est arrêté). Même traitement et même
 * accusé Kafka que le topic {@code payment.reversal} ; un doublon répond {@code ALREADY_REVERSED}.
 */
@RestController
@RequestMapping("/api/issuer/reversals")
@Tag(name = "Reversals")
public class ReversalController {

    private final ReversalService reversals;

    public ReversalController(ReversalService reversals) {
        this.reversals = reversals;
    }

    @PostMapping
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Annuler une autorisation et libérer sa provision (idempotent, pierre tombale si inconnue)")
    public ResponseEntity<ReversalResponse> reverse(
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @RequestHeader(value = AuthorizationController.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody ReversalRequest request) {
        AuthorizationController.requireSameId(transactionIdHeader, TransactionContext.HEADER, request.transactionId());
        AuthorizationController.requireSameId(idempotencyKey, AuthorizationController.IDEMPOTENCY_KEY,
                request.transactionId());
        try (TransactionContext.Scope ignored = TransactionContext.open(request.transactionId())) {
            ReversalResponse response = reversals.reverse(request.transactionId(), request.reason(), request.amount());
            return ResponseEntity.ok().header(TransactionContext.HEADER, request.transactionId().toString())
                    .body(response);
        }
    }
}

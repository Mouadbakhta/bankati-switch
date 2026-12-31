package com.cartati.issuer.web;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.issuer.common.web.TransactionContext;
import com.cartati.issuer.dto.RefundRequest;
import com.cartati.issuer.dto.RefundResponse;
import com.cartati.issuer.service.RefundService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Remboursement demandé par le switch (jeton de service). {@code Idempotency-Key} = refundId ;
 * {@code X-Transaction-Id} = transactionId. Rejeu : même corps + {@code Idempotent-Replayed: true}.
 */
@RestController
@RequestMapping("/api/issuer/refunds")
@Tag(name = "Refunds")
public class RefundController {

    private final RefundService refunds;

    public RefundController(RefundService refunds) {
        this.refunds = refunds;
    }

    @PostMapping
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Rembourser tout ou partie d'une transaction capturée (somme ≤ capturé ; idempotent sur refundId)")
    public ResponseEntity<RefundResponse> refund(
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @RequestHeader(value = AuthorizationController.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RefundRequest request) {
        AuthorizationController.requireSameId(transactionIdHeader, TransactionContext.HEADER, request.transactionId());
        AuthorizationController.requireSameId(idempotencyKey, AuthorizationController.IDEMPOTENCY_KEY,
                request.refundId());
        try (TransactionContext.Scope ignored = TransactionContext.open(request.transactionId())) {
            RefundService.Result result;
            try {
                result = refunds.refund(request.refundId(), request.transactionId(), request.amount());
            } catch (DataIntegrityViolationException race) {
                // Même refundId traité au même moment pour une autre transaction (autre verrou) : clé primaire
                result = refunds.replayAfterRace(request.refundId(), request.transactionId(), request.amount());
            }
            return Replay.respond(result.response(), result.replayed(), request.transactionId());
        }
    }
}

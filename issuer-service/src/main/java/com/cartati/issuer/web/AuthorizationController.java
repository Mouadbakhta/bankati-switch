package com.cartati.issuer.web;

import java.util.Optional;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.issuer.common.web.TransactionContext;
import com.cartati.issuer.dto.IssuerAuthorizationRequest;
import com.cartati.issuer.dto.IssuerAuthorizationResponse;
import com.cartati.issuer.exception.TransactionIdMismatchException;
import com.cartati.issuer.service.AuthorizationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Autorisations demandées par le switch (jeton de service). Un refus métier n'est pas une erreur HTTP :
 * 200 avec {@code status: REFUSEE} et {@code refusalCode}. Rejeu : même corps + {@code Idempotent-Replayed: true}.
 */
@RestController
@RequestMapping("/api/issuer/authorizations")
@Tag(name = "Autorisations")
public class AuthorizationController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final AuthorizationService authorizationService;

    public AuthorizationController(AuthorizationService authorizationService) {
        this.authorizationService = authorizationService;
    }

    @PostMapping
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Décider une autorisation et poser la provision (idempotent sur transactionId)")
    public ResponseEntity<IssuerAuthorizationResponse> authorize(
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody IssuerAuthorizationRequest request) {
        UUID transactionId = request.transactionId();
        requireSameId(transactionIdHeader, TransactionContext.HEADER, transactionId);
        requireSameId(idempotencyKey, IDEMPOTENCY_KEY, transactionId);
        // En-tête absent : le transactionId du corps entre quand même dans le MDC (tous les logs de la décision)
        try (TransactionContext.Scope ignored = TransactionContext.open(transactionId)) {
            AuthorizationService.Result result = authorizationService.authorize(request);
            return Replay.respond(result.response(), result.replayed(), transactionId);
        }
    }

    @GetMapping("/{transactionId}")
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "État d'une autorisation chez l'émetteur (après une réponse perdue)")
    public IssuerAuthorizationResponse findById(@PathVariable UUID transactionId) {
        return authorizationService.findByTransactionId(transactionId);
    }

    /** Un en-tête présent doit désigner le transactionId du corps (transmis inchangé de A jusqu'à C). */
    static void requireSameId(String header, String headerName, UUID transactionId) {
        if (header != null && !TransactionContext.parse(header).equals(Optional.of(transactionId))) {
            throw new TransactionIdMismatchException(headerName);
        }
    }
}

package com.cartati.issuer.web;

import java.util.Optional;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.issuer.common.error.InvalidRequestException;
import com.cartati.issuer.common.web.TransactionContext;
import com.cartati.issuer.config.OpenApiConfig;
import com.cartati.issuer.dto.AuthorizationOperationResponse;
import com.cartati.issuer.dto.AuthorizationStateResponse;
import com.cartati.issuer.dto.CancelRequest;
import com.cartati.issuer.dto.CaptureRequest;
import com.cartati.issuer.dto.IssuerAuthorizationRequest;
import com.cartati.issuer.dto.IssuerAuthorizationResponse;
import com.cartati.issuer.dto.OtpRequest;
import com.cartati.issuer.dto.RefundRequest;
import com.cartati.issuer.exception.IdempotencyKeyMissingException;
import com.cartati.issuer.idempotency.IdempotentResponse;
import com.cartati.issuer.service.AuthorizationService;
import com.cartati.issuer.service.CancelService;
import com.cartati.issuer.service.CaptureService;
import com.cartati.issuer.service.OtpService;
import com.cartati.issuer.service.RefundService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * Routes appelées par le switch, et par lui seul (contrat ABC, section 6 ; accès contrôlé par SecurityConfig). Un refus
 * bancaire n'est pas une erreur HTTP : 200 avec {@code status: REFUSEE} et {@code declineCode}. Rejeu : même corps,
 * avec {@code Idempotent-Replayed: true}.
 */
@RestController
@RequestMapping("/api/issuer/authorizations")
@Tag(name = "Autorisations")
@SecurityRequirement(name = OpenApiConfig.CLIENT_ID)
@SecurityRequirement(name = OpenApiConfig.CLIENT_SECRET)
public class AuthorizationController {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final AuthorizationService authorizations;
    private final OtpService otps;
    private final CaptureService captures;
    private final CancelService cancellations;
    private final RefundService refunds;

    public AuthorizationController(AuthorizationService authorizations, OtpService otps, CaptureService captures,
                                   CancelService cancellations, RefundService refunds) {
        this.authorizations = authorizations;
        this.otps = otps;
        this.captures = captures;
        this.cancellations = cancellations;
        this.refunds = refunds;
    }

    @PostMapping
    @Operation(summary = "Décider une autorisation et poser la provision")
    @ApiResponse(responseCode = "200",
            content = @Content(schema = @Schema(implementation = IssuerAuthorizationResponse.class)))
    public ResponseEntity<String> authorize(
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody IssuerAuthorizationRequest request) {
        TransactionContext.set(request.transactionId());
        requireKey(idempotencyKey, request.transactionId(), "transactionId");
        return respond(authorizations.authorize(request));
    }

    @GetMapping("/{transactionId}")
    @Operation(summary = "État actuel d'une autorisation (après une réponse perdue)")
    public AuthorizationStateResponse findById(@PathVariable UUID transactionId) {
        return authorizations.findByTransactionId(transactionId);
    }

    @PostMapping("/{transactionId}/otp")
    @Operation(summary = "Vérifier l'OTP et finaliser l'autorisation (3 essais)")
    @ApiResponse(responseCode = "200",
            content = @Content(schema = @Schema(implementation = IssuerAuthorizationResponse.class)))
    public ResponseEntity<String> verifyOtp(
            @PathVariable UUID transactionId,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody OtpRequest request) {
        requireKey(idempotencyKey, transactionId, "transactionId");
        return respond(otps.verify(transactionId, request.otp()));
    }

    @PostMapping("/{transactionId}/capture")
    @Operation(summary = "Capturer la totalité du montant autorisé (débit définitif)")
    @ApiResponse(responseCode = "200",
            content = @Content(schema = @Schema(implementation = AuthorizationOperationResponse.class)))
    public ResponseEntity<String> capture(
            @PathVariable UUID transactionId,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody CaptureRequest request) {
        requireKey(idempotencyKey, request.operationId(), "operationId");
        return respond(captures.capture(transactionId, request.operationId(), request.amount()));
    }

    @PostMapping("/{transactionId}/cancel")
    @Operation(summary = "Annuler une autorisation non capturée et libérer sa provision")
    @ApiResponse(responseCode = "200",
            content = @Content(schema = @Schema(implementation = AuthorizationOperationResponse.class)))
    public ResponseEntity<String> cancel(
            @PathVariable UUID transactionId,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody CancelRequest request) {
        requireKey(idempotencyKey, request.operationId(), "operationId");
        return respond(cancellations.cancel(transactionId, request.operationId()));
    }

    @PostMapping("/{transactionId}/refunds")
    @Operation(summary = "Rembourser tout ou partie d'une transaction capturée")
    @ApiResponse(responseCode = "200",
            content = @Content(schema = @Schema(implementation = AuthorizationOperationResponse.class)))
    public ResponseEntity<String> refund(
            @PathVariable UUID transactionId,
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RefundRequest request) {
        requireKey(idempotencyKey, request.operationId(), "operationId");
        return respond(refunds.refund(transactionId, request.operationId(), request.amount(), request.reason()));
    }

    private static void requireKey(String header, UUID expected, String field) {
        if (header == null || header.isBlank()) {
            throw new IdempotencyKeyMissingException();
        }
        if (!TransactionContext.parse(header).equals(Optional.of(expected))) {
            throw new InvalidRequestException("L'en-tête Idempotency-Key doit être égal à " + field);
        }
    }

    private static ResponseEntity<String> respond(IdempotentResponse response) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(response.status())
                .contentType(MediaType.APPLICATION_JSON);
        if (response.replayed()) {
            builder.header(AccountController.IDEMPOTENT_REPLAYED, "true");
        }
        return builder.body(response.body());
    }
}

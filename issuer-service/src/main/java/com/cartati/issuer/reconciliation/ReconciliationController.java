package com.cartati.issuer.reconciliation;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Réconciliations des fichiers de compensation (contrat : tag reconciliations). Back-office : AGENT, ADMIN. */
@RestController
@RequestMapping("/api/issuer/reconciliations")
@Tag(name = "reconciliations")
@PreAuthorize("hasAnyRole('ADMIN', 'AGENT')")
public class ReconciliationController {

    static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

    private final ReconciliationService reconciliations;
    private final ReconciliationRegistry registry;

    public ReconciliationController(ReconciliationService reconciliations, ReconciliationRegistry registry) {
        this.reconciliations = reconciliations;
        this.registry = registry;
    }

    @GetMapping
    @Operation(summary = "Réconciliations effectuées, de la plus récente à la plus ancienne")
    public List<ReconciliationResponse> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate businessDate) {
        return registry.list(businessDate).stream().map(ReconciliationResponse::summary).toList();
    }

    @PostMapping
    @Operation(summary = "Réconcilier un fichier de compensation du switch (idempotent par fichier)")
    public ResponseEntity<ReconciliationResponse> run(@Valid @RequestBody ReconciliationRunRequest request) {
        ReconciliationService.Result result = reconciliations.reconcile(request.fileId());
        Reconciliation r = result.reconciliation();
        ReconciliationResponse body = ReconciliationResponse.detail(r, registry.discrepancies(r.getId()));
        return result.replayed()
                ? ResponseEntity.ok().header(IDEMPOTENT_REPLAYED, "true").body(body)
                : ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @GetMapping("/{reconciliationId}")
    @Operation(summary = "Réconciliation et liste de ses écarts")
    public ReconciliationResponse get(@PathVariable UUID reconciliationId) {
        Reconciliation r = registry.get(reconciliationId);
        return ReconciliationResponse.detail(r, registry.discrepancies(r.getId()));
    }
}

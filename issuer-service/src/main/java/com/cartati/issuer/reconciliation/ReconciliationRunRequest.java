package com.cartati.issuer.reconciliation;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** Réconciliation demandée par la console pour un fichier du switch. */
public record ReconciliationRunRequest(@NotNull UUID fileId) {
}

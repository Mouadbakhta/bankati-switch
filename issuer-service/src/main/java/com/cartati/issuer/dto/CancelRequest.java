package com.cartati.issuer.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** Annulation d'une autorisation non capturée. */
public record CancelRequest(@NotNull UUID operationId) {
}

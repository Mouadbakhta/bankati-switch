package com.cartati.issuer.dto;

import jakarta.validation.constraints.NotNull;

import com.cartati.issuer.domain.BlockReason;

/** TEMPORARY (déblocable), LOST ou STOLEN (opposition définitive). */
public record BlockCardRequest(@NotNull BlockReason reason) {
}

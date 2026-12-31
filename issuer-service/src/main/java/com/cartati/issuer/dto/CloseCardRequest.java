package com.cartati.issuer.dto;

import java.util.UUID;

/** Clôture d'une carte. {@code refundAccountId} : compte courant qui reçoit le solde d'une prépayée (défaut : le premier compte courant du porteur). */
public record CloseCardRequest(UUID refundAccountId) {
}

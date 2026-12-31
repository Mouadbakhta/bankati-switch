package com.cartati.issuer.reconciliation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Ce que le switch annonce d'un fichier (événement clearing.file.ready, ou {@code GET /api/switch/clearing/files/{id}}) :
 * le contenu téléchargé doit lui correspondre (empreinte, en-tête, totaux de contrôle).
 */
public record AnnouncedFile(
        UUID fileId,
        String issuerId,
        LocalDate businessDate,
        int sequence,
        Instant periodStart,
        Instant periodEnd,
        int lineCount,
        long captureTotal,
        long refundTotal,
        String checksum
) {
}

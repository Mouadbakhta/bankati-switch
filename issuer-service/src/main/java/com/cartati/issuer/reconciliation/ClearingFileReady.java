package com.cartati.issuer.reconciliation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Message du topic {@code clearing.file.ready}, publié par le switch (contrat events.yaml). Clé = fileId. */
public record ClearingFileReady(
        UUID eventId,
        String eventType,
        UUID fileId,
        String issuerId,
        LocalDate businessDate,
        Integer sequence,
        Instant periodStart,
        Instant periodEnd,
        Integer lineCount,
        Long captureTotal,
        Long refundTotal,
        Long netAmount,
        String checksum,
        String contentPath,
        Instant generatedAt,
        Instant occurredAt
) {

    public static final String TYPE = "ClearingFileReady";

    /** Champs obligatoires du contrat présents (sinon le message part en DLT). */
    public boolean hasRequiredFields() {
        return eventId != null && TYPE.equals(eventType) && fileId != null && issuerId != null
                && businessDate != null && sequence != null && periodStart != null && periodEnd != null
                && lineCount != null && captureTotal != null && refundTotal != null && checksum != null;
    }

    public AnnouncedFile announced() {
        return new AnnouncedFile(fileId, issuerId, businessDate, sequence, periodStart, periodEnd, lineCount,
                captureTotal, refundTotal, checksum);
    }
}

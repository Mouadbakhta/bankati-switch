package com.cartati.issuer.reconciliation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Réconciliation (contrat issuer.yaml : Reconciliation). {@code discrepancies} absent de la liste. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReconciliationResponse(
        UUID reconciliationId,
        UUID fileId,
        String issuerId,
        LocalDate businessDate,
        int sequence,
        Instant periodStart,
        Instant periodEnd,
        ReconciliationStatus status,
        String invalidReason,
        int fileLineCount,
        long fileCaptureTotal,
        long fileRefundTotal,
        int issuerLineCount,
        long issuerCaptureTotal,
        long issuerRefundTotal,
        int matchedCount,
        int discrepancyCount,
        Instant reconciledAt,
        List<DiscrepancyResponse> discrepancies
) {

    /** Écart, sans champ nul (contrat). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DiscrepancyResponse(DiscrepancyType type, ClearingLineType lineType, UUID transactionId,
                                      UUID refundId, String maskedPan, String merchantId, Long fileAmount,
                                      Long issuerAmount) {

        static DiscrepancyResponse of(Discrepancy d) {
            return new DiscrepancyResponse(d.type(), d.lineType(), d.transactionId(), d.refundId(), d.maskedPan(),
                    d.merchantId(), d.fileAmount(), d.issuerAmount());
        }
    }

    public static ReconciliationResponse summary(Reconciliation r) {
        return of(r, null);
    }

    public static ReconciliationResponse detail(Reconciliation r, List<Discrepancy> discrepancies) {
        return of(r, discrepancies.stream().map(DiscrepancyResponse::of).toList());
    }

    private static ReconciliationResponse of(Reconciliation r, List<DiscrepancyResponse> discrepancies) {
        return new ReconciliationResponse(r.getId(), r.getFileId(), r.getIssuerId(), r.getBusinessDate(),
                r.getSequence(), r.getPeriodStart(), r.getPeriodEnd(), r.getStatus(), r.getInvalidReason(),
                r.getFileLineCount(), r.getFileCaptureTotal(), r.getFileRefundTotal(), r.getIssuerLineCount(),
                r.getIssuerCaptureTotal(), r.getIssuerRefundTotal(), r.getMatchedCount(), r.getDiscrepancyCount(),
                r.getReconciledAt(), discrepancies);
    }
}

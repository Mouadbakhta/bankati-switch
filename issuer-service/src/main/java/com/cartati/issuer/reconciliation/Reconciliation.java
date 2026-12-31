package com.cartati.issuer.reconciliation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Réconciliation d'un fichier de compensation (une par fichier). Ouverte RUNNING avant le job, COMPLETED avec ses
 * totaux et ses écarts, ou inscrite directement INVALID_FILE si le contenu ne correspond pas à son annonce.
 */
@Entity
@Table(name = "reconciliations")
public class Reconciliation {

    @Id
    private UUID id;

    @Column(name = "file_id", nullable = false, updatable = false)
    private UUID fileId;

    @Column(name = "issuer_id", nullable = false, length = 32, updatable = false)
    private String issuerId;

    @Column(name = "business_date", nullable = false, updatable = false)
    private LocalDate businessDate;

    @Column(nullable = false, updatable = false)
    private int sequence;

    @Column(name = "period_start", nullable = false, updatable = false)
    private Instant periodStart;

    @Column(name = "period_end", nullable = false, updatable = false)
    private Instant periodEnd;

    @Column(nullable = false, length = 64, updatable = false)
    private String checksum;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15)
    private ReconciliationStatus status;

    @Column(name = "invalid_reason", length = 300, updatable = false)
    private String invalidReason;

    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String content;

    @Column(name = "file_line_count", nullable = false)
    private int fileLineCount;

    @Column(name = "file_capture_total", nullable = false)
    private long fileCaptureTotal;

    @Column(name = "file_refund_total", nullable = false)
    private long fileRefundTotal;

    @Column(name = "issuer_line_count", nullable = false)
    private int issuerLineCount;

    @Column(name = "issuer_capture_total", nullable = false)
    private long issuerCaptureTotal;

    @Column(name = "issuer_refund_total", nullable = false)
    private long issuerRefundTotal;

    @Column(name = "matched_count", nullable = false)
    private int matchedCount;

    @Column(name = "discrepancy_count", nullable = false)
    private int discrepancyCount;

    @Column(name = "reconciled_at")
    private Instant reconciledAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // Wrapper : null = entité neuve (persist), un second fichier identique échoue sur la contrainte unique
    @Version
    private Long version;

    protected Reconciliation() {
    }

    /** Fichier conforme à son annonce : réconciliation ouverte, le job va la remplir. */
    public static Reconciliation start(AnnouncedFile file, String content, Instant now) {
        Reconciliation r = from(file, content, now);
        r.status = ReconciliationStatus.RUNNING;
        r.fileLineCount = file.lineCount();
        r.fileCaptureTotal = file.captureTotal();
        r.fileRefundTotal = file.refundTotal();
        return r;
    }

    /** Fichier refusé (empreinte, en-tête ou totaux faux) : inscrit avec le motif, sans rien rapprocher. */
    public static Reconciliation invalid(AnnouncedFile file, String content, String reason, Instant now) {
        Reconciliation r = from(file, content, now);
        r.status = ReconciliationStatus.INVALID_FILE;
        r.invalidReason = reason.substring(0, Math.min(reason.length(), 300));
        r.reconciledAt = now;
        return r;
    }

    private static Reconciliation from(AnnouncedFile file, String content, Instant now) {
        Reconciliation r = new Reconciliation();
        r.id = UUID.randomUUID();
        r.fileId = Objects.requireNonNull(file.fileId(), "fileId");
        r.issuerId = Objects.requireNonNull(file.issuerId(), "issuerId");
        r.businessDate = Objects.requireNonNull(file.businessDate(), "businessDate");
        r.sequence = file.sequence();
        r.periodStart = Objects.requireNonNull(file.periodStart(), "periodStart");
        r.periodEnd = Objects.requireNonNull(file.periodEnd(), "periodEnd");
        r.checksum = Objects.requireNonNull(file.checksum(), "checksum");
        r.content = Objects.requireNonNull(content, "content");
        r.createdAt = now;
        return r;
    }

    /** Résultat du rapprochement (job terminé). */
    public void complete(int issuerLines, long issuerCaptures, long issuerRefunds, int matched, int discrepancies,
                         Instant now) {
        if (status != ReconciliationStatus.RUNNING) {
            throw new IllegalStateException("Réconciliation " + id + " déjà " + status);
        }
        issuerLineCount = issuerLines;
        issuerCaptureTotal = issuerCaptures;
        issuerRefundTotal = issuerRefunds;
        matchedCount = matched;
        discrepancyCount = discrepancies;
        reconciledAt = now;
        status = ReconciliationStatus.COMPLETED;
    }

    public boolean isRunning() {
        return status == ReconciliationStatus.RUNNING;
    }

    public UUID getId() { return id; }
    public UUID getFileId() { return fileId; }
    public String getIssuerId() { return issuerId; }
    public LocalDate getBusinessDate() { return businessDate; }
    public int getSequence() { return sequence; }
    public Instant getPeriodStart() { return periodStart; }
    public Instant getPeriodEnd() { return periodEnd; }
    public String getChecksum() { return checksum; }
    public ReconciliationStatus getStatus() { return status; }
    public String getInvalidReason() { return invalidReason; }
    public String getContent() { return content; }
    public int getFileLineCount() { return fileLineCount; }
    public long getFileCaptureTotal() { return fileCaptureTotal; }
    public long getFileRefundTotal() { return fileRefundTotal; }
    public int getIssuerLineCount() { return issuerLineCount; }
    public long getIssuerCaptureTotal() { return issuerCaptureTotal; }
    public long getIssuerRefundTotal() { return issuerRefundTotal; }
    public int getMatchedCount() { return matchedCount; }
    public int getDiscrepancyCount() { return discrepancyCount; }
    public Instant getReconciledAt() { return reconciledAt; }
    public Instant getCreatedAt() { return createdAt; }
}

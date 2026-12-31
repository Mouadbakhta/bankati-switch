package com.cartati.issuer.support;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.cartati.issuer.reconciliation.AnnouncedFile;
import com.cartati.issuer.reconciliation.ClearingFileFormat;
import com.github.tomakehurst.wiremock.WireMockServer;

/**
 * Fichiers de compensation tels que le switch les produit (contrat switch.yaml, downloadClearingFile), et leur
 * publication sur le switch simulé (WireMock) : description JSON + contenu CSV.
 */
public final class ClearingFiles {

    public static final String PAN = "453210******0010";

    private final UUID fileId = UUID.randomUUID();
    private final String issuerId;
    private final LocalDate businessDate;
    private final Instant start;
    private final Instant end;
    private final List<String> lines = new ArrayList<>();
    private int captureCount;
    private long captureTotal;
    private int refundCount;
    private long refundTotal;

    private ClearingFiles(String issuerId, LocalDate businessDate) {
        this.issuerId = issuerId;
        this.businessDate = businessDate;
        this.start = businessDate.minusDays(1).atTime(LocalTime.of(23, 0)).toInstant(ZoneOffset.UTC);
        this.end = businessDate.atTime(LocalTime.of(23, 0)).toInstant(ZoneOffset.UTC);
    }

    /** Journée {@code D} = [D-1 23:00Z, D 23:00Z). */
    public static ClearingFiles day(String issuerId, LocalDate businessDate) {
        return new ClearingFiles(issuerId, businessDate);
    }

    /** Midi UTC de la journée : un instant sûrement dans la période. */
    public Instant noon() {
        return businessDate.atTime(12, 0).toInstant(ZoneOffset.UTC);
    }

    public ClearingFiles capture(UUID transactionId, long amount, Instant at) {
        lines.add(String.join(";", "D", "CAPTURE", transactionId.toString(), "", "BANK_A", "M-0000000001", PAN,
                Long.toString(amount), "MAD", at.toString(), "AUT001"));
        captureCount++;
        captureTotal += amount;
        return this;
    }

    public ClearingFiles refund(UUID transactionId, UUID refundId, long amount, Instant at) {
        lines.add(String.join(";", "D", "REFUND", transactionId.toString(), refundId.toString(), "BANK_A",
                "M-0000000001", PAN, Long.toString(amount), "MAD", at.toString(), "AUT001"));
        refundCount++;
        refundTotal += amount;
        return this;
    }

    public UUID fileId() {
        return fileId;
    }

    public String content() {
        StringBuilder csv = new StringBuilder();
        csv.append(String.join(";", "H", fileId.toString(), issuerId, businessDate.toString(), "1", start.toString(),
                end.toString(), end.plusSeconds(60).toString())).append('\n');
        lines.forEach(line -> csv.append(line).append('\n'));
        csv.append(String.join(";", "T", Integer.toString(lines.size()), Integer.toString(captureCount),
                Long.toString(captureTotal), Integer.toString(refundCount), Long.toString(refundTotal),
                Long.toString(captureTotal - refundTotal))).append('\n');
        return csv.toString();
    }

    public AnnouncedFile announced() {
        return new AnnouncedFile(fileId, issuerId, businessDate, 1, start, end, lines.size(), captureTotal,
                refundTotal, ClearingFileFormat.sha256(content()));
    }

    /** Description JSON (contrat : ClearingFile). */
    public String description() {
        AnnouncedFile a = announced();
        return """
                {"fileId":"%s","issuerId":"%s","businessDate":"%s","sequence":1,"trigger":"MANUAL",\
                "periodStart":"%s","periodEnd":"%s","lineCount":%d,"captureCount":%d,"captureTotal":%d,\
                "refundCount":%d,"refundTotal":%d,"netAmount":%d,"checksum":"%s","generatedAt":"%s"}"""
                .formatted(fileId, issuerId, businessDate, start, end, a.lineCount(), captureCount, captureTotal,
                        refundCount, refundTotal, captureTotal - refundTotal, a.checksum(), end.plusSeconds(60));
    }

    /** Le switch simulé sert ce fichier (contenu éventuellement altéré pour les tests d'intégrité). */
    public ClearingFiles servedBy(WireMockServer server, String servedContent) {
        server.stubFor(get(urlEqualTo("/api/switch/clearing/files/" + fileId))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
                        .withBody(description())));
        server.stubFor(get(urlEqualTo("/api/switch/clearing/files/" + fileId + "/content"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/csv;charset=UTF-8")
                        .withBody(servedContent)));
        return this;
    }

    public ClearingFiles servedBy(WireMockServer server) {
        return servedBy(server, content());
    }
}

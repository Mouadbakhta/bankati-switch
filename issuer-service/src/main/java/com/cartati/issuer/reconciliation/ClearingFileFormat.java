package com.cartati.issuer.reconciliation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Lecture et contrôle du CSV de compensation du switch (contrat switch.yaml, {@code downloadClearingFile}) :
 * <pre>
 * H;fileId;issuerId;businessDate;sequence;periodStart;periodEnd;generatedAt
 * D;CAPTURE|REFUND;transactionId;refundId;acquirerId;merchantId;maskedPan;amount;currency;occurredAt;authorizationCode
 * T;lineCount;captureCount;captureTotal;refundCount;refundTotal;netAmount
 * </pre>
 * Un fichier qui ne correspond pas à son annonce (empreinte, en-tête, totaux) ou mal formé est refusé en entier :
 * rien n'est rapproché, la réconciliation est inscrite INVALID_FILE avec le motif.
 */
public final class ClearingFileFormat {

    private static final int D_FIELDS = 11;

    private ClearingFileFormat() {
    }

    /** Ligne D lue (H et T : vide). {@link IllegalArgumentException} si elle est mal formée. */
    public static Optional<ClearingFileLine> parseLine(String line) {
        if (!line.startsWith("D;")) {
            return Optional.empty();
        }
        String[] f = line.split(";", -1);
        if (f.length != D_FIELDS) {
            throw new IllegalArgumentException(D_FIELDS + " champs attendus, " + f.length + " lus");
        }
        ClearingLineType type = ClearingLineType.valueOf(f[1]);
        UUID refundId = f[3].isEmpty() ? null : UUID.fromString(f[3]);
        if ((type == ClearingLineType.REFUND) != (refundId != null)) {
            throw new IllegalArgumentException("refundId attendu pour un REFUND et seulement pour lui");
        }
        long amount = Long.parseLong(f[7]);
        if (amount <= 0) {
            throw new IllegalArgumentException("montant en centimes strictement positif attendu : " + f[7]);
        }
        return Optional.of(new ClearingFileLine(type, UUID.fromString(f[2]), refundId, emptyToNull(f[5]),
                emptyToNull(f[6]), amount, Instant.parse(f[9])));
    }

    /** Motif de refus du contenu, ou vide si le fichier est conforme à son annonce. */
    public static Optional<String> check(AnnouncedFile announced, String content) {
        if (!sha256(content).equals(announced.checksum())) {
            return Optional.of("Empreinte SHA-256 du contenu différente de celle annoncée");
        }
        List<String> rows = content.lines().toList();
        if (rows.size() < 2 || !rows.get(0).startsWith("H;") || !rows.get(rows.size() - 1).startsWith("T;")) {
            return Optional.of("Fichier sans en-tête H ou sans totaux T");
        }
        try {
            String header = checkHeader(announced, rows.get(0).split(";", -1));
            if (header != null) {
                return Optional.of(header);
            }
            List<ClearingFileLine> lines = new ArrayList<>();
            Set<String> keys = new HashSet<>();
            for (int i = 1; i < rows.size() - 1; i++) {
                ClearingFileLine line;
                try {
                    line = parseLine(rows.get(i)).orElseThrow(() -> new IllegalArgumentException("ligne D attendue"));
                } catch (RuntimeException e) {
                    return Optional.of("Ligne " + (i + 1) + " illisible : " + e.getMessage());
                }
                if (!keys.add(line.lineType() + ":" + line.operationId())) {
                    return Optional.of("Ligne " + (i + 1) + " : opération en double " + line.operationId());
                }
                lines.add(line);
            }
            return Optional.ofNullable(checkTotals(announced, rows.get(rows.size() - 1).split(";", -1), lines));
        } catch (RuntimeException e) {
            return Optional.of("En-tête ou totaux illisibles : " + e.getMessage());
        }
    }

    private static String checkHeader(AnnouncedFile announced, String[] h) {
        if (h.length != 8) {
            return "En-tête H : 8 champs attendus, " + h.length + " lus";
        }
        boolean same = UUID.fromString(h[1]).equals(announced.fileId()) && h[2].equals(announced.issuerId())
                && LocalDate.parse(h[3]).equals(announced.businessDate())
                && Integer.parseInt(h[4]) == announced.sequence()
                && parseInstant(h[5]).equals(announced.periodStart()) && parseInstant(h[6]).equals(announced.periodEnd());
        return same ? null : "En-tête H différent de l'annonce (fichier, émetteur, journée, rang ou période)";
    }

    private static String checkTotals(AnnouncedFile announced, String[] t, List<ClearingFileLine> lines) {
        if (t.length != 7) {
            return "Totaux T : 7 champs attendus, " + t.length + " lus";
        }
        long captures = 0;
        long refunds = 0;
        int captureCount = 0;
        for (ClearingFileLine line : lines) {
            if (line.lineType() == ClearingLineType.CAPTURE) {
                captureCount++;
                captures = Math.addExact(captures, line.amount());
            } else {
                refunds = Math.addExact(refunds, line.amount());
            }
        }
        boolean consistent = Integer.parseInt(t[1]) == lines.size() && Integer.parseInt(t[2]) == captureCount
                && Long.parseLong(t[3]) == captures && Integer.parseInt(t[4]) == lines.size() - captureCount
                && Long.parseLong(t[5]) == refunds && Long.parseLong(t[6]) == captures - refunds;
        if (!consistent) {
            return "Totaux de contrôle T faux par rapport aux lignes D";
        }
        if (announced.lineCount() != lines.size() || announced.captureTotal() != captures
                || announced.refundTotal() != refunds) {
            return "Totaux du fichier différents de ceux annoncés";
        }
        return null;
    }

    public static String sha256(String content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }

    private static Instant parseInstant(String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("date illisible : " + value, e);
        }
    }

    private static String emptyToNull(String value) {
        return value.isEmpty() ? null : value;
    }
}

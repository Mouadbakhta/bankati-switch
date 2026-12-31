package com.cartati.issuer.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.cartati.issuer.support.ClearingFiles;

class ClearingFileFormatTest {

    private static final LocalDate DAY = LocalDate.parse("2026-12-12");
    private static final Instant NOON = Instant.parse("2026-12-12T12:00:00Z");

    private static ClearingFiles file() {
        UUID tx = UUID.randomUUID();
        return ClearingFiles.day("BANK_C", DAY).capture(tx, 1250, NOON).refund(tx, UUID.randomUUID(), 250, NOON);
    }

    @Test
    void a_file_matching_its_announcement_is_accepted() {
        ClearingFiles file = file();

        assertThat(ClearingFileFormat.check(file.announced(), file.content())).isEmpty();
    }

    @Test
    void a_capture_line_is_keyed_by_its_transaction_and_a_refund_by_its_refund_id() {
        UUID tx = UUID.randomUUID();
        UUID refund = UUID.randomUUID();
        ClearingFileLine capture = ClearingFileFormat.parseLine("D;CAPTURE;" + tx
                + ";;BANK_A;M-1;453210******0010;1250;MAD;2026-12-12T10:15:30.512Z;A1B2C3").orElseThrow();
        ClearingFileLine refunded = ClearingFileFormat.parseLine("D;REFUND;" + tx + ";" + refund
                + ";BANK_A;M-1;453210******0010;250;MAD;2026-12-12T11:00:00Z;").orElseThrow();

        assertThat(capture.operationId()).isEqualTo(tx);
        assertThat(capture.amount()).isEqualTo(1250);
        assertThat(capture.occurredAt()).isEqualTo(Instant.parse("2026-12-12T10:15:30.512Z"));
        assertThat(refunded.operationId()).isEqualTo(refund);
        assertThat(ClearingFileFormat.parseLine("T;0;0;0;0;0;0")).isEmpty();
    }

    @Test
    void a_tampered_content_is_refused_by_its_checksum() {
        ClearingFiles file = file();
        String tampered = file.content().replace(";1250;", ";1350;");

        assertThat(ClearingFileFormat.check(file.announced(), tampered)).hasValueSatisfying(
                reason -> assertThat(reason).contains("Empreinte"));
    }

    @Test
    void wrong_control_totals_are_refused_even_with_a_matching_checksum() {
        ClearingFiles file = file();
        String wrongTotals = file.content().replace("T;2;1;1250;1;250;1000", "T;2;1;1250;1;250;999");
        AnnouncedFile announced = new AnnouncedFile(file.fileId(), "BANK_C", DAY, 1, file.announced().periodStart(),
                file.announced().periodEnd(), 2, 1250, 250, ClearingFileFormat.sha256(wrongTotals));

        assertThat(ClearingFileFormat.check(announced, wrongTotals)).hasValueSatisfying(
                reason -> assertThat(reason).contains("Totaux de contrôle"));
    }

    @Test
    void totals_different_from_the_announcement_are_refused() {
        ClearingFiles file = file();
        AnnouncedFile a = file.announced();
        AnnouncedFile announced = new AnnouncedFile(a.fileId(), a.issuerId(), a.businessDate(), a.sequence(),
                a.periodStart(), a.periodEnd(), a.lineCount(), a.captureTotal() + 1, a.refundTotal(), a.checksum());

        assertThat(ClearingFileFormat.check(announced, file.content())).hasValueSatisfying(
                reason -> assertThat(reason).contains("annoncés"));
    }

    @Test
    void a_header_of_another_file_or_a_duplicated_operation_is_refused() {
        ClearingFiles file = file();
        AnnouncedFile a = file.announced();
        AnnouncedFile otherFile = new AnnouncedFile(UUID.randomUUID(), a.issuerId(), a.businessDate(), a.sequence(),
                a.periodStart(), a.periodEnd(), a.lineCount(), a.captureTotal(), a.refundTotal(), a.checksum());
        assertThat(ClearingFileFormat.check(otherFile, file.content())).hasValueSatisfying(
                reason -> assertThat(reason).contains("En-tête"));

        UUID tx = UUID.randomUUID();
        ClearingFiles duplicated = ClearingFiles.day("BANK_C", DAY).capture(tx, 100, NOON).capture(tx, 100, NOON);
        assertThat(ClearingFileFormat.check(duplicated.announced(), duplicated.content())).hasValueSatisfying(
                reason -> assertThat(reason).contains("en double"));
    }

    @Test
    void a_malformed_line_is_refused() {
        assertThatThrownBy(() -> ClearingFileFormat.parseLine("D;CAPTURE;pas-un-uuid"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ClearingFileFormat.parseLine("D;CAPTURE;" + UUID.randomUUID()
                + ";;BANK_A;M;453210******0010;12.5;MAD;2026-12-12T10:00:00Z;"))
                .isInstanceOf(NumberFormatException.class);
        assertThatThrownBy(() -> ClearingFileFormat.parseLine("D;REFUND;" + UUID.randomUUID()
                + ";;BANK_A;M;453210******0010;125;MAD;2026-12-12T10:00:00Z;"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

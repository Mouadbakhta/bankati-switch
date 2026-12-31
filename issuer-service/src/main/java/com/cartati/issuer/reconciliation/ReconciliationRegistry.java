package com.cartati.issuer.reconciliation;

import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registre des réconciliations (transactions courtes autour du job). Une seule par fichier : la contrainte unique
 * sur {@code file_id} départage un fichier livré deux fois en même temps (Kafka et console).
 */
@Service
@Transactional(readOnly = true)
public class ReconciliationRegistry {

    private static final Set<ReconciliationStatus> VISIBLE =
            EnumSet.of(ReconciliationStatus.COMPLETED, ReconciliationStatus.INVALID_FILE);

    private final ReconciliationRepository reconciliations;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ReconciliationRegistry(ReconciliationRepository reconciliations, JdbcTemplate jdbc, Clock clock) {
        this.reconciliations = reconciliations;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Optional<Reconciliation> findByFileId(UUID fileId) {
        return reconciliations.findByFileId(fileId);
    }

    /** {@code DataIntegrityViolationException} si le fichier a déjà sa réconciliation. */
    @Transactional
    public Reconciliation start(AnnouncedFile file, String content) {
        return reconciliations.saveAndFlush(Reconciliation.start(file, content, clock.instant()));
    }

    /** {@code DataIntegrityViolationException} si le fichier a déjà sa réconciliation. */
    @Transactional
    public Reconciliation invalid(AnnouncedFile file, String content, String reason) {
        return reconciliations.saveAndFlush(Reconciliation.invalid(file, content, reason, clock.instant()));
    }

    /** Job en échec : rien n'est gardé (lignes et écarts supprimés en cascade), le fichier pourra être repris. */
    @Transactional
    public void discard(UUID id) {
        reconciliations.deleteById(id);
    }

    /** Réconciliation terminée (une réconciliation en cours n'est pas exposée). */
    public Reconciliation get(UUID id) {
        return reconciliations.findById(id).filter(r -> !r.isRunning())
                .orElseThrow(() -> new ReconciliationNotFoundException(id));
    }

    public List<Reconciliation> list(LocalDate businessDate) {
        return businessDate == null
                ? reconciliations.findTop100ByStatusInOrderByBusinessDateDescSequenceDescCreatedAtDesc(VISIBLE)
                : reconciliations.findTop100ByStatusInAndBusinessDateOrderBySequenceDescCreatedAtDesc(VISIBLE,
                        businessDate);
    }

    public List<Discrepancy> discrepancies(UUID reconciliationId) {
        return jdbc.query("""
                SELECT discrepancy_type, line_type, transaction_id, refund_id, masked_pan, merchant_id, file_amount,
                       issuer_amount
                FROM reconciliation_discrepancies WHERE reconciliation_id = ?
                ORDER BY discrepancy_type, line_type, transaction_id, refund_id""",
                (rs, i) -> new Discrepancy(DiscrepancyType.valueOf(rs.getString("discrepancy_type")),
                        ClearingLineType.valueOf(rs.getString("line_type")),
                        rs.getObject("transaction_id", UUID.class), rs.getObject("refund_id", UUID.class),
                        rs.getString("masked_pan"), rs.getString("merchant_id"),
                        rs.getObject("file_amount", Long.class), rs.getObject("issuer_amount", Long.class)),
                reconciliationId);
    }
}

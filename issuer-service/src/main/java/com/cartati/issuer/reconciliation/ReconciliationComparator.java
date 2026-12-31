package com.cartati.issuer.reconciliation;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Étape de rapprochement du job, en SQL (aucune opération n'est chargée en mémoire) : jointure externe complète
 * entre les lignes du fichier et les opérations de l'émetteur datées de la période du fichier.
 * <ul>
 *   <li>captures : {@code authorizations.captured_at} dans la période, clé transactionId, montant capturé ;</li>
 *   <li>remboursements : {@code refunds.created_at} dans la période, clé refundId, montant.</li>
 * </ul>
 * Les dates sont celles de l'émetteur, celles que le switch a recopiées dans le fichier : les deux côtés coupent
 * la journée au même instant.
 */
@Component
public class ReconciliationComparator {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationComparator.class);

    /** Opérations de l'émetteur dans la période [?, ?) : captures puis remboursements. */
    private static final String ISSUER_OPERATIONS = """
            SELECT 'CAPTURE' AS line_type, a.transaction_id AS operation_id, a.transaction_id, NULL::uuid AS refund_id,
                   a.captured_amount AS amount, a.masked_pan, a.merchant_id
            FROM authorizations a WHERE a.captured_at >= ? AND a.captured_at < ?
            UNION ALL
            SELECT 'REFUND', r.refund_id, r.transaction_id, r.refund_id, r.amount, a.masked_pan, a.merchant_id
            FROM refunds r JOIN authorizations a ON a.transaction_id = r.transaction_id
            WHERE r.created_at >= ? AND r.created_at < ?
            """;

    private final ReconciliationRepository reconciliations;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ReconciliationComparator(ReconciliationRepository reconciliations, JdbcTemplate jdbc, Clock clock) {
        this.reconciliations = reconciliations;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void compare(UUID reconciliationId) {
        Reconciliation reconciliation = reconciliations.findById(reconciliationId)
                .orElseThrow(() -> new IllegalStateException("Réconciliation ouverte introuvable : " + reconciliationId));
        OffsetDateTime start = reconciliation.getPeriodStart().atOffset(ZoneOffset.UTC);
        OffsetDateTime end = reconciliation.getPeriodEnd().atOffset(ZoneOffset.UTC);

        int discrepancies = jdbc.update("WITH issuer_ops AS (" + ISSUER_OPERATIONS + """
                ), file_ops AS (
                    SELECT line_type, operation_id, transaction_id, refund_id, amount, masked_pan, merchant_id
                    FROM reconciliation_lines WHERE reconciliation_id = ?
                )
                INSERT INTO reconciliation_discrepancies (reconciliation_id, line_type, operation_id, discrepancy_type,
                    transaction_id, refund_id, merchant_id, masked_pan, file_amount, issuer_amount)
                SELECT ?, COALESCE(f.line_type, i.line_type), COALESCE(f.operation_id, i.operation_id),
                       CASE WHEN i.operation_id IS NULL THEN 'MANQUANT_CHEZ_EMETTEUR'
                            WHEN f.operation_id IS NULL THEN 'MANQUANT_DANS_FICHIER'
                            ELSE 'MONTANT_DIFFERENT' END,
                       COALESCE(f.transaction_id, i.transaction_id), COALESCE(f.refund_id, i.refund_id),
                       COALESCE(i.merchant_id, f.merchant_id), COALESCE(i.masked_pan, f.masked_pan),
                       f.amount, i.amount
                FROM file_ops f
                FULL OUTER JOIN issuer_ops i ON i.line_type = f.line_type AND i.operation_id = f.operation_id
                WHERE i.operation_id IS NULL OR f.operation_id IS NULL OR i.amount <> f.amount
                """, start, end, start, end, reconciliationId, reconciliationId);

        Map<String, Object> issuer = jdbc.queryForMap("""
                SELECT count(*) AS line_count,
                       COALESCE(sum(amount) FILTER (WHERE line_type = 'CAPTURE'), 0) AS capture_total,
                       COALESCE(sum(amount) FILTER (WHERE line_type = 'REFUND'), 0) AS refund_total
                FROM (""" + ISSUER_OPERATIONS + ") ops", start, end, start, end);
        Integer missingOrDifferent = jdbc.queryForObject("SELECT count(*) FROM reconciliation_discrepancies "
                + "WHERE reconciliation_id = ? AND discrepancy_type <> 'MANQUANT_DANS_FICHIER'", Integer.class,
                reconciliationId);
        int matched = reconciliation.getFileLineCount() - (missingOrDifferent == null ? 0 : missingOrDifferent);

        reconciliation.complete(((Number) issuer.get("line_count")).intValue(),
                ((Number) issuer.get("capture_total")).longValue(), ((Number) issuer.get("refund_total")).longValue(),
                matched, discrepancies, clock.instant());
        reconciliations.flush();
        if (discrepancies > 0) {
            log.warn("Réconciliation du fichier {} ({} n°{}) : {} écart(s), {} opération(s) concordante(s)",
                    reconciliation.getFileId(), reconciliation.getBusinessDate(), reconciliation.getSequence(),
                    discrepancies, matched);
        } else {
            log.info("Réconciliation du fichier {} ({} n°{}) sans écart : {} opération(s) concordante(s)",
                    reconciliation.getFileId(), reconciliation.getBusinessDate(), reconciliation.getSequence(), matched);
        }
    }
}

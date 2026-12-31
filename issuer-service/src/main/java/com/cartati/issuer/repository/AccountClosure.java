package com.cartati.issuer.repository;

import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Clôture d'un compte prépayé en UNE instruction : le solde est vidé, le compte passe CLOSED et l'ancien
 * disponible est renvoyé (à rembourser), seulement s'il n'a aucune provision en cours. Pas de lecture préalable
 * du solde : une recharge ou un paiement concurrent est appliqué avant (et alors remboursé) ou trouve le compte
 * clôturé (et échoue), jamais perdu. JDBC car Spring Data ne sait pas renvoyer une valeur d'un UPDATE.
 */
@Repository
public class AccountClosure {

    private static final String DRAIN_AND_CLOSE = """
            WITH old AS (SELECT id, available FROM accounts WHERE id = ? FOR UPDATE)
            UPDATE accounts a SET available = 0, status = 'CLOSED'
            FROM old
            WHERE a.id = old.id AND a.account_type = 'PREPAID' AND a.status = 'OPEN' AND a.held = 0
            RETURNING old.available
            """;

    private final JdbcTemplate jdbc;

    public AccountClosure(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Montant vidé (en centimes, éventuellement 0) ; vide si le compte n'est pas une prépayée ouverte sans provision. */
    @Transactional(propagation = Propagation.MANDATORY)
    public OptionalLong drainAndClose(UUID accountId) {
        List<Long> drained = jdbc.query(DRAIN_AND_CLOSE, (rs, i) -> rs.getLong(1), accountId);
        return drained.isEmpty() ? OptionalLong.empty() : OptionalLong.of(drained.get(0));
    }
}

package com.cartati.issuer.repository;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verrou PostgreSQL par {@code transactionId} ({@code pg_advisory_xact_lock}), relâché automatiquement à la fin
 * de la transaction. Tout ce qui touche une transaction (autorisation, OTP, reversal, capture) le prend d'abord :
 * deux demandes du même transactionId (doublon, ou reversal qui croise l'autorisation) sont traitées l'une après
 * l'autre, et la seconde voit la décision validée de la première. La clé primaire reste le filet de sécurité.
 */
@Component
public class TransactionLock {

    private final JdbcTemplate jdbc;

    public TransactionLock(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Doit être appelé dans une transaction : le verrou vit jusqu'à son commit ou son rollback. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(UUID transactionId) {
        long key = transactionId.getMostSignificantBits() ^ transactionId.getLeastSignificantBits();
        jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> null, key);
    }
}

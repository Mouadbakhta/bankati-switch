package com.cartati.issuer.repository;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.cartati.issuer.domain.Account;

/**
 * Les soldes ne changent QUE par ces UPDATE atomiques : la base fait le calcul et le contrôle sous le verrou de
 * la ligne, deux mouvements simultanés ne peuvent donc ni se perdre ni rendre le compte négatif.
 * Chaque appel s'accompagne d'une écriture au ledger dans la même transaction (appelant {@code @Transactional}).
 */
public interface AccountRepository extends JpaRepository<Account, UUID> {

    List<Account> findByCardholderIdOrderByCreatedAt(UUID cardholderId);

    /** Crédit du disponible d'un compte ouvert (versement, remboursement). Renvoie 1, ou 0 (inconnu ou clôturé). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE accounts SET available = available + :amount WHERE id = :id AND status = 'OPEN'",
            nativeQuery = true)
    int credit(@Param("id") UUID id, @Param("amount") long amount);

    /**
     * Débit du disponible d'un compte ouvert (compte courant qui finance une recharge), SEULEMENT si le disponible
     * suffit : contrôle et écriture en une instruction. Renvoie 1, ou 0 (solde insuffisant, compte clôturé).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE accounts SET available = available - :amount "
            + "WHERE id = :id AND status = 'OPEN' AND available >= :amount", nativeQuery = true)
    int debit(@Param("id") UUID id, @Param("amount") long amount);

    /**
     * Recharge d'une prépayée : crédit SEULEMENT si le compte est une prépayée ouverte et si le solde total
     * (disponible + provisions) reste sous le plafond KYC. Une recharge et un paiement simultanés touchent la
     * même ligne : PostgreSQL les applique l'un après l'autre sous le verrou de ligne, aucun ne se perd.
     * Renvoie 1, ou 0 (plafond dépassé, compte clôturé, pas une prépayée).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE accounts SET available = available + :amount "
            + "WHERE id = :id AND account_type = 'PREPAID' AND status = 'OPEN' "
            + "AND available + held + :amount <= max_balance", nativeQuery = true)
    int topUp(@Param("id") UUID id, @Param("amount") long amount);

    /**
     * Nouveau niveau KYC d'une prépayée ouverte, refusé (0) si le solde actuel dépasse déjà le nouveau plafond.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE accounts SET kyc_level = :level, max_balance = :ceiling "
            + "WHERE id = :id AND account_type = 'PREPAID' AND status = 'OPEN' AND available + held <= :ceiling",
            nativeQuery = true)
    int changeKyc(@Param("id") UUID id, @Param("level") String level, @Param("ceiling") long ceiling);

    /**
     * Pose d'une provision : le disponible baisse et la provision monte, SEULEMENT si le disponible suffit.
     * Contrôle et écriture en une instruction sous le verrou de la ligne (pas de lire-vérifier-écrire) :
     * deux autorisations simultanées ne peuvent pas dépenser le même argent.
     * Renvoie 1 si la provision est posée, 0 si le solde est insuffisant.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE accounts SET available = available - :amount, held = held + :amount "
            + "WHERE id = :id AND status = 'OPEN' AND available >= :amount", nativeQuery = true)
    int hold(@Param("id") UUID id, @Param("amount") long amount);

    /**
     * Libération d'une provision (reversal, annulation) : la provision baisse et le disponible remonte, SEULEMENT
     * si la provision du compte la couvre. Renvoie 1, ou 0 si la provision manque (incohérence, jamais attendue).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE accounts SET available = available + :amount, held = held - :amount "
            + "WHERE id = :id AND held >= :amount", nativeQuery = true)
    int release(@Param("id") UUID id, @Param("amount") long amount);

    /**
     * Capture : la provision {@code held} de l'autorisation disparaît, dont {@code released} (le reliquat non
     * capturé) revient au disponible ; le reste est débité définitivement. Une instruction, SEULEMENT si la
     * provision du compte la couvre. Pas de condition sur le statut du compte : une provision posée reste
     * capturable. Renvoie 1, ou 0 si la provision manque (incohérence, jamais attendue).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE accounts SET held = held - :held, available = available + :released "
            + "WHERE id = :id AND held >= :held", nativeQuery = true)
    int capture(@Param("id") UUID id, @Param("held") long held, @Param("released") long released);
}

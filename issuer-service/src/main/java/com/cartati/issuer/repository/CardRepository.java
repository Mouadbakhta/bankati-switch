package com.cartati.issuer.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

import com.cartati.issuer.domain.Card;

public interface CardRepository extends JpaRepository<Card, UUID> {

    /** Recherche par empreinte HMAC du PAN (index unique) : l'autorisation ne déchiffre jamais toute la table. */
    Optional<Card> findByPanHash(String panHash);

    boolean existsByPanHash(String panHash);

    List<Card> findByAccountIdOrderByCreatedAt(UUID accountId);

    /**
     * Carte verrouillée (SELECT ... FOR UPDATE) jusqu'à la fin de la transaction : les autorisations d'une même
     * carte sont décidées l'une après l'autre, donc le calcul des plafonds consommés ne peut pas être doublé
     * par une autorisation concurrente, et un blocage simultané est vu.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Card c WHERE c.id = :id")
    Optional<Card> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Consommation d'une virtuelle à usage unique : ACTIVE → USED en une instruction (la carte est déjà verrouillée
     * par l'autorisation en cours). Renvoie 1, ou 0 si elle n'était plus ACTIVE.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE cards SET status = 'USED', version = version + 1 WHERE id = :id AND status = 'ACTIVE'",
            nativeQuery = true)
    int markUsed(@Param("id") UUID id);

    /** Même verrou, la carte étant désignée par l'empreinte de son PAN (autorisation). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Card c WHERE c.panHash = :panHash")
    Optional<Card> findByPanHashForUpdate(@Param("panHash") String panHash);

    /** Même verrou, la carte étant désignée par sa référence (paiement WALLET). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Card c WHERE c.cardRef = :cardRef")
    Optional<Card> findByCardRefForUpdate(@Param("cardRef") String cardRef);
}

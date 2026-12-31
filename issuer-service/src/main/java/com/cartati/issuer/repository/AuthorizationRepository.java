package com.cartati.issuer.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.Authorization;

public interface AuthorizationRepository extends JpaRepository<Authorization, UUID> {

    /** Opérations d'un compte (index account_id, created_at). */
    Page<Authorization> findByAccountId(UUID accountId, Pageable pageable);

    /** Montant consommé par une carte depuis {@code since}, en centimes (autorisations ayant donné lieu à dépense). */
    @Query("SELECT COALESCE(SUM(a.amount), 0) FROM Authorization a "
            + "WHERE a.cardId = :cardId AND a.createdAt >= :since AND a.status IN :statuses")
    long sumAmountSince(@Param("cardId") UUID cardId, @Param("since") Instant since,
                        @Param("statuses") Collection<TransactionStatus> statuses);
}

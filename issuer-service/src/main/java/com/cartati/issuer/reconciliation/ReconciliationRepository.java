package com.cartati.issuer.reconciliation;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ReconciliationRepository extends JpaRepository<Reconciliation, UUID> {

    Optional<Reconciliation> findByFileId(UUID fileId);

    List<Reconciliation> findTop100ByStatusInOrderByBusinessDateDescSequenceDescCreatedAtDesc(
            Collection<ReconciliationStatus> statuses);

    List<Reconciliation> findTop100ByStatusInAndBusinessDateOrderBySequenceDescCreatedAtDesc(
            Collection<ReconciliationStatus> statuses, LocalDate businessDate);
}

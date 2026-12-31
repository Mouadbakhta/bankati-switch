package com.cartati.issuer.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import com.cartati.issuer.domain.LedgerEntry;
import com.cartati.issuer.domain.LedgerEntryType;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    Optional<LedgerEntry> findByOperationIdAndType(UUID operationId, LedgerEntryType type);

    Page<LedgerEntry> findByAccountId(UUID accountId, Pageable pageable);

    long countByOperationIdAndType(UUID operationId, LedgerEntryType type);
}

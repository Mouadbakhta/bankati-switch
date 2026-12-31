package com.cartati.issuer.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cartati.issuer.domain.ReversalTombstone;

public interface ReversalTombstoneRepository extends JpaRepository<ReversalTombstone, UUID> {
}

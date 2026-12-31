package com.cartati.issuer.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cartati.issuer.domain.Cardholder;

public interface CardholderRepository extends JpaRepository<Cardholder, UUID> {

    Optional<Cardholder> findByUserId(UUID userId);

    boolean existsByUserId(UUID userId);
}

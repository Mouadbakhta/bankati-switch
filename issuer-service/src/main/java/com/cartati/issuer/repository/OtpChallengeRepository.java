package com.cartati.issuer.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cartati.issuer.domain.OtpChallenge;

public interface OtpChallengeRepository extends JpaRepository<OtpChallenge, UUID> {
}

package com.cartati.issuer.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/**
 * Défi OTP d'une autorisation en ligne. Ne contient que l'empreinte du code. Règles : durée de vie limitée,
 * {@code maxAttempts} essais au total (un renvoi change le code mais ne rend pas d'essai), comparaison à temps
 * constant.
 */
@Entity
@Table(name = "otp_challenges")
public class OtpChallenge {

    /** Résultat d'un essai. */
    public enum Outcome {
        /** Bon code, dans les temps. */
        ACCEPTED,
        /** Mauvais code, il reste des essais. */
        WRONG,
        /** Mauvais code et plus aucun essai. */
        EXHAUSTED,
        /** Code expiré (bon ou mauvais). */
        EXPIRED
    }

    @Id
    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "otp_hash", nullable = false, length = 64)
    private String otpHash;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "attempts_left", nullable = false)
    private int attemptsLeft;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    protected OtpChallenge() {
        // requis par JPA
    }

    public static OtpChallenge create(UUID transactionId, String otpHash, Instant expiresAt, int maxAttempts,
                                      Instant now) {
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("Au moins un essai");
        }
        OtpChallenge challenge = new OtpChallenge();
        challenge.transactionId = Objects.requireNonNull(transactionId, "transactionId");
        challenge.otpHash = Objects.requireNonNull(otpHash, "otpHash");
        challenge.expiresAt = expiresAt.truncatedTo(ChronoUnit.MICROS);
        challenge.attemptsLeft = maxAttempts;
        challenge.createdAt = now.truncatedTo(ChronoUnit.MICROS);
        challenge.updatedAt = challenge.createdAt;
        return challenge;
    }

    /** Nouveau code : l'ancien est invalidé, les essais restants sont conservés. */
    public void renew(String newOtpHash, Instant newExpiresAt, Instant now) {
        if (attemptsLeft == 0) {
            throw new IllegalStateException("Plus aucun essai : le défi est terminé");
        }
        otpHash = Objects.requireNonNull(newOtpHash, "newOtpHash");
        expiresAt = newExpiresAt.truncatedTo(ChronoUnit.MICROS);
        updatedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** Un essai : consomme un essai s'il est faux. Un code expiré est refusé même s'il est juste. */
    public Outcome attempt(String candidateHash, Instant now) {
        updatedAt = now.truncatedTo(ChronoUnit.MICROS);
        if (attemptsLeft == 0) {
            return Outcome.EXHAUSTED;
        }
        if (!now.isBefore(expiresAt)) {
            return Outcome.EXPIRED;
        }
        if (MessageDigest.isEqual(otpHash.getBytes(StandardCharsets.US_ASCII),
                candidateHash.getBytes(StandardCharsets.US_ASCII))) {
            return Outcome.ACCEPTED;
        }
        attemptsLeft--;
        return attemptsLeft == 0 ? Outcome.EXHAUSTED : Outcome.WRONG;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public int getAttemptsLeft() {
        return attemptsLeft;
    }

    /** Jamais l'empreinte. */
    @Override
    public String toString() {
        return "OtpChallenge[" + transactionId + ", essais=" + attemptsLeft + ", expire=" + expiresAt + "]";
    }
}

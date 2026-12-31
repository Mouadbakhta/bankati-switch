package com.cartati.issuer.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.cartati.issuer.domain.OtpChallenge.Outcome;

class OtpChallengeTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");
    private static final Instant EXPIRY = NOW.plus(Duration.ofMinutes(5));

    @Test
    void the_right_code_in_time_is_accepted_without_consuming_an_attempt() {
        OtpChallenge challenge = OtpChallenge.create(UUID.randomUUID(), "good", EXPIRY, 3, NOW);
        assertThat(challenge.attempt("good", NOW.plusSeconds(60))).isEqualTo(Outcome.ACCEPTED);
        assertThat(challenge.getAttemptsLeft()).isEqualTo(3);
    }

    @Test
    void three_wrong_codes_exhaust_the_challenge() {
        OtpChallenge challenge = OtpChallenge.create(UUID.randomUUID(), "good", EXPIRY, 3, NOW);
        assertThat(challenge.attempt("bad", NOW)).isEqualTo(Outcome.WRONG);
        assertThat(challenge.attempt("bad", NOW)).isEqualTo(Outcome.WRONG);
        assertThat(challenge.attempt("bad", NOW)).isEqualTo(Outcome.EXHAUSTED);
        assertThat(challenge.getAttemptsLeft()).isZero();
        // Une fois épuisé, même le bon code est refusé
        assertThat(challenge.attempt("good", NOW)).isEqualTo(Outcome.EXHAUSTED);
    }

    @Test
    void a_code_is_expired_at_its_expiry_instant() {
        OtpChallenge challenge = OtpChallenge.create(UUID.randomUUID(), "good", EXPIRY, 3, NOW);
        assertThat(challenge.attempt("good", EXPIRY)).isEqualTo(Outcome.EXPIRED);
        assertThat(challenge.getAttemptsLeft()).isEqualTo(3);
    }

    @Test
    void a_wrong_code_consumes_an_attempt_but_keeps_the_code_and_its_expiry() {
        OtpChallenge challenge = OtpChallenge.create(UUID.randomUUID(), "good", EXPIRY, 3, NOW);
        challenge.attempt("bad", NOW);

        assertThat(challenge.getAttemptsLeft()).isEqualTo(2);
        assertThat(challenge.getExpiresAt()).isEqualTo(EXPIRY);
        assertThat(challenge.attempt("other", NOW.plusSeconds(130))).isEqualTo(Outcome.WRONG);
        assertThat(challenge.attempt("good", NOW.plusSeconds(130))).isEqualTo(Outcome.ACCEPTED);
    }

    @Test
    void the_hash_never_appears_in_to_string() {
        OtpChallenge challenge = OtpChallenge.create(UUID.randomUUID(), "secret-hash", EXPIRY, 3, NOW);
        assertThat(challenge.toString()).doesNotContain("secret-hash");
    }
}

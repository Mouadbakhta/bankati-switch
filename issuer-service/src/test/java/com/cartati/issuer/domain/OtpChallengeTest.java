package com.cartati.issuer.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
        // Une fois épuisé, même le bon code est refusé, et un renvoi est impossible
        assertThat(challenge.attempt("good", NOW)).isEqualTo(Outcome.EXHAUSTED);
        assertThatThrownBy(() -> challenge.renew("new", EXPIRY, NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void a_code_is_expired_at_its_expiry_instant() {
        OtpChallenge challenge = OtpChallenge.create(UUID.randomUUID(), "good", EXPIRY, 3, NOW);
        assertThat(challenge.attempt("good", EXPIRY)).isEqualTo(Outcome.EXPIRED);
        assertThat(challenge.getAttemptsLeft()).isEqualTo(3);
    }

    @Test
    void renewing_replaces_the_code_and_the_expiry_but_keeps_the_attempts() {
        OtpChallenge challenge = OtpChallenge.create(UUID.randomUUID(), "old", EXPIRY, 3, NOW);
        challenge.attempt("bad", NOW);
        challenge.renew("new", EXPIRY.plusSeconds(120), NOW.plusSeconds(120));

        assertThat(challenge.getAttemptsLeft()).isEqualTo(2);
        assertThat(challenge.getExpiresAt()).isEqualTo(EXPIRY.plusSeconds(120));
        assertThat(challenge.attempt("old", NOW.plusSeconds(130))).isEqualTo(Outcome.WRONG);
        assertThat(challenge.attempt("new", NOW.plusSeconds(130))).isEqualTo(Outcome.ACCEPTED);
    }

    @Test
    void the_hash_never_appears_in_to_string() {
        OtpChallenge challenge = OtpChallenge.create(UUID.randomUUID(), "secret-hash", EXPIRY, 3, NOW);
        assertThat(challenge.toString()).doesNotContain("secret-hash");
    }
}

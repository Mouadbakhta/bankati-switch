package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Capture d'une autorisation : débit définitif, reliquat libéré, idempotence, transitions interdites. */
class CaptureIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private AuthorizationRepository authorizationRepository;
    @Autowired
    private LedgerEntryRepository ledgerRepository;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    private UUID authorized(IssuedCard card, long amount) throws Exception {
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, amount, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));
        return transactionId;
    }

    private void assertBalance(IssuedCard card, long available, long held) {
        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(available));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(held));
    }

    @Test
    void a_full_capture_consumes_the_hold_without_touching_the_available_balance() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 12_550);
        assertBalance(card, 87_450, 12_550);

        fixtures.capture(transactionId, 12_550)
                .andExpect(status().isOk())
                .andExpect(header().string("X-Transaction-Id", transactionId.toString()))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.capturedAmount").value(12_550))
                .andExpect(jsonPath("$.capturedAt").exists());

        assertBalance(card, 87_450, 0);
        assertThat(ledgerRepository.findByOperationIdAndType(transactionId, LedgerEntryType.CAPTURE).orElseThrow()
                .getAmount()).isEqualTo(Money.ofCents(12_550));
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.RELEASE)).isZero();
        assertThat(authorizationRepository.findById(transactionId).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.CAPTUREE);
    }

    @Test
    void a_partial_capture_releases_the_remainder() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 10_000);

        fixtures.capture(transactionId, 7_500).andExpect(jsonPath("$.capturedAmount").value(7_500));

        assertBalance(card, 92_500, 0);
        assertThat(ledgerRepository.findByOperationIdAndType(transactionId, LedgerEntryType.RELEASE).orElseThrow()
                .getAmount()).isEqualTo(Money.ofCents(2_500));
    }

    @Test
    void the_same_capture_is_replayed_and_another_amount_is_a_conflict() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 5_000);
        String first = fixtures.capture(transactionId, 4_000).andReturn().getResponse().getContentAsString();

        String replay = fixtures.capture(transactionId, 4_000)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();
        assertThat(fixtures.json(replay)).isEqualTo(fixtures.json(first));

        fixtures.capture(transactionId, 5_000)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertBalance(card, 96_000, 0);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.CAPTURE)).isEqualTo(1);
    }

    @Test
    void capturing_more_than_authorized_is_refused_and_changes_nothing() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 5_000);

        fixtures.capture(transactionId, 5_001)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("MONTANT_SUPERIEUR_AUTORISE"));

        assertBalance(card, 95_000, 5_000);
        assertThat(authorizationRepository.findById(transactionId).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.AUTORISEE);
    }

    @Test
    void only_an_authorized_transaction_can_be_captured() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(1_000);
        UUID refused = UUID.randomUUID();
        fixtures.authorize(refused, card, 5_000, "POS").andExpect(jsonPath("$.status").value("REFUSEE"));
        fixtures.capture(refused, 5_000)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSITION_INTERDITE"));

        UUID cancelled = authorized(card, 500);
        mvc.perform(post("/api/issuer/reversals").with(service())
                        .header("X-Transaction-Id", cancelled.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + cancelled + "\",\"reason\":\"MERCHANT_CANCEL\","
                                + "\"requestedAt\":\"" + Instant.now() + "\"}"))
                .andExpect(jsonPath("$.result").value("RELEASED"));
        fixtures.capture(cancelled, 500).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSITION_INTERDITE"));

        fixtures.capture(UUID.randomUUID(), 500)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_INCONNUE"));
        assertBalance(card, 1_000, 0);
    }

    @Test
    void a_captured_transaction_can_no_longer_be_reversed() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 5_000);
        fixtures.capture(transactionId, 5_000).andExpect(status().isOk());

        mvc.perform(post("/api/issuer/reversals").with(service())
                        .header("X-Transaction-Id", transactionId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\",\"reason\":\"MERCHANT_CANCEL\","
                                + "\"requestedAt\":\"" + Instant.now() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSITION_INTERDITE"));
        assertBalance(card, 95_000, 0);
    }

    @Test
    void a_card_blocked_after_the_authorization_can_still_be_captured() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 5_000);
        mvc.perform(post("/api/issuer/cards/" + card.cardId() + "/block").with(agent())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"STOLEN\"}"))
                .andExpect(status().isOk());

        fixtures.capture(transactionId, 5_000).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTUREE"));
        assertBalance(card, 95_000, 0);
    }

    @Test
    void the_transaction_id_header_must_match_the_body() throws Exception {
        UUID transactionId = UUID.randomUUID();
        mvc.perform(post("/api/issuer/captures").with(service())
                        .header("X-Transaction-Id", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\",\"amount\":100}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/issuer/captures").with(service())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\",\"amount\":12.5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
}

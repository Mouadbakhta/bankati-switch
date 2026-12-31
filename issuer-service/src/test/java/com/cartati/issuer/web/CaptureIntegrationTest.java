package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.switchClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.IllegalTransitionException;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.domain.ReversalReason;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.service.ReversalService;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Capture d'une autorisation : débit définitif et total, idempotence, transitions interdites. */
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

    @Autowired
    private ReversalService reversalService;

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

        UUID operationId = UUID.randomUUID();
        fixtures.capture(operationId, transactionId, 12_550)
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.capturedAmount").value(12_550))
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.operationId").value(operationId.toString()))
                .andExpect(jsonPath("$.operationType").value("CAPTURE"))
                .andExpect(jsonPath("$.refundedAmount").value(0))
                .andExpect(jsonPath("$.processedAt").exists());

        assertBalance(card, 87_450, 0);
        assertThat(ledgerRepository.findByOperationIdAndType(transactionId, LedgerEntryType.CAPTURE).orElseThrow()
                .getAmount()).isEqualTo(Money.ofCents(12_550));
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.RELEASE)).isZero();
        var captured = authorizationRepository.findById(transactionId).orElseThrow();
        assertThat(captured.getStatus()).isEqualTo(TransactionStatus.CAPTUREE);
        assertThat(captured.getCaptureOperationId()).isEqualTo(operationId);
    }

    @Test
    void a_partial_capture_is_refused_and_changes_nothing() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 10_000);

        fixtures.capture(transactionId, 7_500)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));

        assertBalance(card, 90_000, 10_000);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.CAPTURE)).isZero();
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.RELEASE)).isZero();
        assertThat(authorizationRepository.findById(transactionId).orElseThrow().getStatus())
                .isEqualTo(TransactionStatus.AUTORISEE);
    }

    @Test
    void the_same_capture_is_replayed_and_another_amount_is_a_conflict() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 5_000);
        UUID operationId = UUID.randomUUID();
        String first = fixtures.capture(operationId, transactionId, 5_000).andReturn().getResponse()
                .getContentAsString();

        String replay = fixtures.capture(operationId, transactionId, 5_000)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();
        assertThat(replay).isEqualTo(first);

        fixtures.capture(operationId, transactionId, 4_000)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        // Une autre opération sur une transaction déjà capturée n'est pas un rejeu
        fixtures.capture(UUID.randomUUID(), transactionId, 5_000)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
        assertBalance(card, 95_000, 0);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.CAPTURE)).isEqualTo(1);
    }

    @Test
    void capturing_more_than_authorized_is_refused_and_changes_nothing() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 5_000);

        fixtures.capture(transactionId, 5_001)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));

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
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));

        UUID cancelled = authorized(card, 500);
        fixtures.cancel(UUID.randomUUID(), cancelled).andExpect(jsonPath("$.status").value("ANNULEE"));
        fixtures.capture(cancelled, 500).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));

        fixtures.capture(UUID.randomUUID(), 500)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
        assertBalance(card, 1_000, 0);
    }

    @Test
    void a_captured_transaction_can_no_longer_be_cancelled_nor_reversed() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = authorized(card, 5_000);
        fixtures.capture(transactionId, 5_000).andExpect(status().isOk());

        fixtures.cancel(UUID.randomUUID(), transactionId)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
        assertThatThrownBy(() -> reversalService.reverse(transactionId, ReversalReason.ISSUER_TIMEOUT, 5_000L))
                .isInstanceOf(IllegalTransitionException.class);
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
    void the_idempotency_key_must_be_the_operation_id_and_the_amount_an_integer() throws Exception {
        UUID transactionId = UUID.randomUUID();
        UUID operationId = UUID.randomUUID();
        mvc.perform(post("/api/issuer/authorizations/" + transactionId + "/capture").with(switchClient())
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operationId\":\"" + operationId + "\",\"amount\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post("/api/issuer/authorizations/" + transactionId + "/capture").with(switchClient())
                        .header("Idempotency-Key", operationId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operationId\":\"" + operationId + "\",\"amount\":12.5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
    }
}

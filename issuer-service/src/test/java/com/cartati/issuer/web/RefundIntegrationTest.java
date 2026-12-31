package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.service;
import static org.assertj.core.api.Assertions.assertThat;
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

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.Holder;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Remboursements totaux et partiels : somme ≤ capturé, idempotence, compte crédité. */
class RefundIntegrationTest extends PostgresIntegrationTest {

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

    private Money available(UUID accountId) {
        return accountRepository.findById(accountId).orElseThrow().getAvailable();
    }

    @Test
    void partial_refunds_add_up_to_a_full_refund_and_never_beyond() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = fixtures.captured(card, 10_000);
        assertThat(available(card.accountId())).isEqualTo(Money.ofCents(90_000));

        UUID first = UUID.randomUUID();
        fixtures.refund(first, tx, 3_000)
                .andExpect(status().isOk())
                .andExpect(header().string("X-Transaction-Id", tx.toString()))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.refundId").value(first.toString()))
                .andExpect(jsonPath("$.amount").value(3_000))
                .andExpect(jsonPath("$.refundedTotal").value(3_000))
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.creditedAccount").value("CARD_ACCOUNT"))
                .andExpect(jsonPath("$.refundedAt").exists());
        fixtures.refund(UUID.randomUUID(), tx, 7_001)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REMBOURSEMENT_EXCESSIF"));
        fixtures.refund(UUID.randomUUID(), tx, 7_000)
                .andExpect(jsonPath("$.refundedTotal").value(10_000))
                .andExpect(jsonPath("$.status").value("REMBOURSEE"));
        fixtures.refund(UUID.randomUUID(), tx, 1)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("REMBOURSEMENT_EXCESSIF"));

        assertThat(available(card.accountId())).isEqualTo(Money.ofCents(100_000));
        var authorization = authorizationRepository.findById(tx).orElseThrow();
        assertThat(authorization.getStatus()).isEqualTo(TransactionStatus.REMBOURSEE);
        assertThat(authorization.getRefundedAmount()).isEqualTo(Money.ofCents(10_000));
        assertThat(ledgerRepository.findByOperationIdAndType(first, LedgerEntryType.REFUND).orElseThrow().getAmount())
                .isEqualTo(Money.ofCents(3_000));
    }

    @Test
    void the_same_refund_is_replayed_without_a_second_credit_and_a_different_one_is_a_conflict() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID tx = fixtures.captured(card, 10_000);
        UUID refundId = UUID.randomUUID();
        String first = fixtures.refund(refundId, tx, 2_500).andReturn().getResponse().getContentAsString();
        fixtures.refund(UUID.randomUUID(), tx, 1_000);

        String replay = fixtures.refund(refundId, tx, 2_500)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();
        assertThat(fixtures.json(replay)).isEqualTo(fixtures.json(first));

        fixtures.refund(refundId, tx, 2_000).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        UUID other = fixtures.captured(card, 5_000);
        fixtures.refund(refundId, other, 2_500).andExpect(status().isConflict());
        assertThat(available(card.accountId())).isEqualTo(Money.ofCents(100_000 - 10_000 - 5_000 + 3_500));
    }

    @Test
    void only_a_captured_transaction_can_be_refunded() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID authorizedOnly = UUID.randomUUID();
        fixtures.authorize(authorizedOnly, card, 5_000, "POS");
        fixtures.refund(UUID.randomUUID(), authorizedOnly, 1_000)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRANSITION_INTERDITE"));
        fixtures.refund(UUID.randomUUID(), UUID.randomUUID(), 1_000)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_INCONNUE"));
        assertThat(available(card.accountId())).isEqualTo(Money.ofCents(95_000));
    }

    @Test
    void a_refund_on_a_virtual_card_credits_its_funding_account() throws Exception {
        Holder holder = fixtures.holder(100_000);
        JsonNode issued = fixtures.json(mvc.perform(post("/api/issuer/cards/virtual").with(client(holder.userId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fundingAccountId\":\"" + holder.currentAccountId()
                                + "\",\"maxAmount\":20000,\"usage\":\"SINGLE_USE\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        IssuedCard virtual = new IssuedCard(UUID.fromString(issued.at("/card/id").asText()), holder.currentAccountId(),
                holder.userId(), issued.get("pan").asText(), issued.get("cvv").asText(),
                issued.at("/card/expiryMonth").asInt(), issued.at("/card/expiryYear").asInt());
        UUID tx = fixtures.captured(virtual, 8_000);

        fixtures.refund(UUID.randomUUID(), tx, 8_000)
                .andExpect(jsonPath("$.creditedAccount").value("FUNDING_ACCOUNT"))
                .andExpect(jsonPath("$.status").value("REMBOURSEE"));
        assertThat(available(holder.currentAccountId())).isEqualTo(Money.ofCents(100_000));
    }

    @Test
    void a_refund_on_a_closed_prepaid_card_goes_to_the_account_that_received_its_balance() throws Exception {
        Holder holder = fixtures.holder(100_000);
        IssuedCard prepaid = fixtures.prepaid(holder, null);
        fixtures.topUp(prepaid.cardId(), UUID.randomUUID(), 20_000, null, agent()).andExpect(status().isCreated());
        UUID tx = fixtures.captured(prepaid, 5_000);
        mvc.perform(post("/api/issuer/cards/" + prepaid.cardId() + "/close").with(agent())).andExpect(status().isOk());
        assertThat(available(holder.currentAccountId())).isEqualTo(Money.ofCents(115_000));

        fixtures.refund(UUID.randomUUID(), tx, 2_000)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creditedAccount").value("FUNDING_ACCOUNT"));
        assertThat(available(holder.currentAccountId())).isEqualTo(Money.ofCents(117_000));
    }

    @Test
    void the_idempotency_key_must_be_the_refund_id() throws Exception {
        UUID tx = UUID.randomUUID();
        UUID refundId = UUID.randomUUID();
        mvc.perform(post("/api/issuer/refunds").with(service())
                        .header("X-Transaction-Id", tx.toString())
                        .header("Idempotency-Key", tx.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refundId\":\"" + refundId + "\",\"transactionId\":\"" + tx + "\",\"amount\":100}"))
                .andExpect(status().isBadRequest());
    }
}

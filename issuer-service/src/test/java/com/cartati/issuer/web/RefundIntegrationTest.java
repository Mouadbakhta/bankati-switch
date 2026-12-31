package com.cartati.issuer.web;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.switchClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.TransactionStatus;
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

    @Autowired
    private JdbcTemplate jdbc;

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
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.length()").value(8))
                .andExpect(jsonPath("$.transactionId").value(tx.toString()))
                .andExpect(jsonPath("$.operationId").value(first.toString()))
                .andExpect(jsonPath("$.operationType").value("REFUND"))
                .andExpect(jsonPath("$.declineCode").value(nullValue()))
                .andExpect(jsonPath("$.capturedAmount").value(10_000))
                .andExpect(jsonPath("$.refundedAmount").value(3_000))
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.processedAt").exists());
        assertThat(creditedAccount(first)).isEqualTo("CARD_ACCOUNT");
        fixtures.refund(UUID.randomUUID(), tx, 7_001)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_REMAINING"));
        fixtures.refund(UUID.randomUUID(), tx, 7_000)
                .andExpect(jsonPath("$.refundedAmount").value(10_000))
                .andExpect(jsonPath("$.status").value("REMBOURSEE"));
        fixtures.refund(UUID.randomUUID(), tx, 1)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REFUND_EXCEEDS_REMAINING"));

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
        assertThat(replay).isEqualTo(first);

        fixtures.refund(refundId, tx, 2_000).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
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
                .andExpect(jsonPath("$.code").value("ILLEGAL_TRANSITION"));
        fixtures.refund(UUID.randomUUID(), UUID.randomUUID(), 1_000)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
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

        UUID refundId = UUID.randomUUID();
        fixtures.refund(refundId, tx, 8_000).andExpect(jsonPath("$.status").value("REMBOURSEE"));
        assertThat(creditedAccount(refundId)).isEqualTo("FUNDING_ACCOUNT");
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

        UUID refundId = UUID.randomUUID();
        fixtures.refund(refundId, tx, 2_000).andExpect(status().isOk());
        assertThat(creditedAccount(refundId)).isEqualTo("FUNDING_ACCOUNT");
        assertThat(available(holder.currentAccountId())).isEqualTo(Money.ofCents(117_000));
    }

    @Test
    void the_idempotency_key_must_be_the_operation_id() throws Exception {
        UUID tx = UUID.randomUUID();
        UUID refundId = UUID.randomUUID();
        mvc.perform(post("/api/issuer/authorizations/" + tx + "/refunds").with(switchClient())
                        .header("Idempotency-Key", tx.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"operationId\":\"" + refundId + "\",\"amount\":100}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void the_optional_reason_is_stored_and_part_of_the_request() throws Exception {
        UUID tx = fixtures.captured(fixtures.cardWithBalance(100_000), 5_000);
        UUID refundId = UUID.randomUUID();

        refundWithReason(refundId, tx, "Article retourné").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT reason FROM refunds WHERE refund_id = ?", String.class, refundId))
                .isEqualTo("Article retourné");
        refundWithReason(refundId, tx, "Autre motif").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        refundWithReason(UUID.randomUUID(), tx, "x".repeat(256)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    private ResultActions refundWithReason(UUID refundId, UUID tx, String reason) throws Exception {
        return mvc.perform(post("/api/issuer/authorizations/" + tx + "/refunds").with(switchClient())
                .header("Idempotency-Key", refundId.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"operationId\":\"" + refundId + "\",\"amount\":100,\"reason\":\"" + reason + "\"}"));
    }

    /** Compte crédité : absent de la réponse du contrat, il se vérifie en base. */
    private String creditedAccount(UUID refundId) {
        return jdbc.queryForObject("SELECT credited_account FROM refunds WHERE refund_id = ?", String.class, refundId);
    }
}

package com.cartati.issuer.web;

import static com.cartati.issuer.support.IssuerFixtures.authorizationBody;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.switchClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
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
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.domain.ReversalTombstone;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.repository.ReversalTombstoneRepository;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Décision d'autorisation à travers l'API (POS : sans OTP), sur PostgreSQL. Chaque code de refus est atteint. */
class AuthorizationIntegrationTest extends PostgresIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private LedgerEntryRepository ledgerRepository;
    @Autowired
    private ReversalTombstoneRepository tombstoneRepository;

    private IssuerFixtures fixtures;

    @BeforeEach
    void setUp() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
    }

    @Test
    void an_authorized_payment_holds_the_amount_and_writes_a_hold_entry() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();

        fixtures.authorize(transactionId, card, 12_550, "POS")
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("X-Transaction-Id"))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.length()").value(9))
                .andExpect(jsonPath("$.issuerId").value("BANK_C"))
                .andExpect(jsonPath("$.maskedPan").value(matchesPattern("^453210\\*{6}\\d{4}$")))
                .andExpect(jsonPath("$.declineCode").value(nullValue()))
                .andExpect(jsonPath("$.decidedAt").exists());

        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(100_000 - 12_550));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(12_550));
        var hold = ledgerRepository.findByOperationIdAndType(transactionId, LedgerEntryType.HOLD).orElseThrow();
        assertThat(hold.getAmount()).isEqualTo(Money.ofCents(12_550));
        assertThat(hold.getTransactionId()).isEqualTo(transactionId);
    }

    @Test
    void insufficient_balance_is_refused_without_any_movement() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(5_000);
        UUID transactionId = UUID.randomUUID();

        expectRefusal(transactionId, card, 5_001, "SOLDE_INSUFFISANT");

        assertBalance(card, 5_000, 0);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.HOLD)).isZero();
    }

    @Test
    void a_blocked_card_is_refused() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        mvc.perform(post("/api/issuer/cards/" + card.cardId() + "/block").with(client(card.userId()))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"TEMPORARY\"}"))
                .andExpect(status().isOk());

        expectRefusal(UUID.randomUUID(), card, 1_000, "CARTE_BLOQUEE");
        assertBalance(card, 100_000, 0);
    }

    @Test
    void an_expired_card_is_refused() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        YearMonth lastMonth = YearMonth.now(ZoneOffset.UTC).minusMonths(1);
        jdbc.update("UPDATE cards SET expiry_month = ?, expiry_year = ? WHERE id = ?",
                lastMonth.getMonthValue(), lastMonth.getYear(), card.cardId());
        IssuedCard expired = new IssuedCard(card.cardId(), card.accountId(), card.userId(), card.pan(), card.cvv(),
                lastMonth.getMonthValue(), lastMonth.getYear());

        expectRefusal(UUID.randomUUID(), expired, 1_000, "CARTE_EXPIREE");
        assertBalance(card, 100_000, 0);
    }

    @Test
    void daily_and_monthly_limits_are_enforced_on_the_cumulated_amount() throws Exception {
        IssuedCard daily = fixtures.cardWithBalance(1_000_000, 50_000L, 200_000L);
        fixtures.authorize(UUID.randomUUID(), daily, 30_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));
        expectRefusal(UUID.randomUUID(), daily, 20_001, "PLAFOND_DEPASSE");
        fixtures.authorize(UUID.randomUUID(), daily, 20_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));

        // Plafond mensuel : 40 000 consommés plus tôt dans le mois (hors plafond du jour), puis 15 000 + 10 000
        IssuedCard monthly = fixtures.cardWithBalance(1_000_000, 50_000L, 60_000L);
        fixtures.authorize(UUID.randomUUID(), monthly, 40_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));
        Instant startOfMonth = YearMonth.now(ZoneOffset.UTC).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        jdbc.update("UPDATE authorizations SET created_at = ? WHERE card_id = ?", Timestamp.from(startOfMonth),
                monthly.cardId());
        fixtures.authorize(UUID.randomUUID(), monthly, 15_000, "POS").andExpect(jsonPath("$.status").value("AUTORISEE"));
        expectRefusal(UUID.randomUUID(), monthly, 10_000, "PLAFOND_DEPASSE");
    }

    @Test
    void wrong_card_data_is_refused_as_suspected_fraud() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        String wrongCvv = card.cvv().equals("000") ? "111" : "000";

        UUID badCvv = UUID.randomUUID();
        fixtures.authorize(badCvv, authorizationBody(badCvv, card.pan(), wrongCvv, card.expiryMonth(),
                        card.expiryYear(), 1_000, "POS"))
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("FRAUDE_SUSPECTEE"))
                .andExpect(jsonPath("$.declineDetail").value("INVALID_CVV"));
        UUID badExpiry = UUID.randomUUID();
        fixtures.authorize(badExpiry, authorizationBody(badExpiry, card.pan(), card.cvv(), card.expiryMonth(),
                        card.expiryYear() + 1, 1_000, "POS"))
                .andExpect(jsonPath("$.declineCode").value("FRAUDE_SUSPECTEE"))
                .andExpect(jsonPath("$.declineDetail").value("INVALID_EXPIRY"));
        assertBalance(card, 100_000, 0);
    }

    @Test
    void an_authorization_arriving_after_its_reversal_is_refused_without_debit() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        tombstoneRepository.save(ReversalTombstone.create(transactionId, "ISSUER_TIMEOUT", Instant.now()));

        expectRefusal(transactionId, card, 1_000, "BANQUE_INDISPONIBLE")
                .andExpect(jsonPath("$.declineDetail").value("REVERSAL_ALREADY_RECEIVED"));

        assertBalance(card, 100_000, 0);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.HOLD)).isZero();
    }

    @Test
    void the_same_request_twice_produces_one_hold_and_the_same_response() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        String body = authorizationBody(transactionId, card, 7_000, "POS");

        String first = fixtures.authorize(transactionId, body).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String second = fixtures.authorize(transactionId, body).andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        assertBalance(card, 93_000, 7_000);
        assertThat(ledgerRepository.countByOperationIdAndType(transactionId, LedgerEntryType.HOLD)).isEqualTo(1);
    }

    @Test
    void a_refusal_is_replayed_too_even_if_the_balance_has_changed_since() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(1_000);
        UUID transactionId = UUID.randomUUID();
        expectRefusal(transactionId, card, 5_000, "SOLDE_INSUFFISANT");
        fixtures.deposit(card.accountId(), 10_000);

        expectRefusal(transactionId, card, 5_000, "SOLDE_INSUFFISANT");
        assertBalance(card, 11_000, 0);
    }

    @Test
    void the_same_transaction_id_with_another_amount_is_a_conflict() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 1_000, "POS").andExpect(status().isOk());

        fixtures.authorize(transactionId, card, 2_000, "POS")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
        assertBalance(card, 99_000, 1_000);
    }

    @Test
    void the_decision_can_be_read_back_by_the_switch() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, card, 1_000, "POS");

        mvc.perform(get("/api/issuer/authorizations/" + transactionId).with(switchClient()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        mvc.perform(get("/api/issuer/authorizations/" + UUID.randomUUID()).with(switchClient()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_NOT_FOUND"));
    }

    @Test
    void an_unknown_card_is_invalid_and_nothing_is_stored() throws Exception {
        UUID transactionId = UUID.randomUUID();
        fixtures.authorize(transactionId, authorizationBody(transactionId, "4532100000000007", "123", 1, 2030,
                        1_000, "POS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CARD"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM authorizations WHERE transaction_id = ?",
                Long.class, transactionId)).isZero();
    }

    @Test
    void invalid_requests_are_rejected() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();

        // CVV obligatoire en ligne
        fixtures.authorize(transactionId, authorizationBody(transactionId, card.pan(), null, card.expiryMonth(),
                        card.expiryYear(), 1_000, "ECOMMERCE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        // Montant décimal
        fixtures.authorize(transactionId, authorizationBody(transactionId, card, 1_000, "POS")
                        .replace("\"amount\":1000", "\"amount\":10.5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_AMOUNT"));
        // Idempotency-Key différente du transactionId
        fixtures.authorize(UUID.randomUUID(), authorizationBody(transactionId, card, 1_000, "POS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        assertBalance(card, 100_000, 0);
    }

    @Test
    void only_the_switch_can_ask_for_an_authorization() throws Exception {
        IssuedCard card = fixtures.cardWithBalance(100_000);
        UUID transactionId = UUID.randomUUID();
        String body = authorizationBody(transactionId, card, 1_000, "POS");

        mvc.perform(post("/api/issuer/authorizations").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/issuer/authorizations").with(client(card.userId()))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        assertBalance(card, 100_000, 0);
    }

    private ResultActions expectRefusal(UUID transactionId, IssuedCard card, long amount, String code) throws Exception {
        return fixtures.authorize(transactionId, card, amount, "POS")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value(code))
                .andExpect(jsonPath("$.authorizationCode").doesNotExist());
    }

    private void assertBalance(IssuedCard card, long available, long held) {
        var account = accountRepository.findById(card.accountId()).orElseThrow();
        assertThat(account.getAvailable()).isEqualTo(Money.ofCents(available));
        assertThat(account.getHeld()).isEqualTo(Money.ofCents(held));
    }
}

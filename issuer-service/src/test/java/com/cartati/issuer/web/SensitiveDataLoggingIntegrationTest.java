package com.cartati.issuer.web;

import static com.cartati.issuer.support.IssuerFixtures.authorizationBody;
import static com.cartati.issuer.support.IssuerFixtures.walletBody;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.switchClient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import com.cartati.issuer.PostgresIntegrationTest;
import com.cartati.issuer.support.IssuerFixtures;
import com.cartati.issuer.support.IssuerFixtures.IssuedCard;
import com.fasterxml.jackson.databind.ObjectMapper;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;

/**
 * Piège « PAN / CVV / OTP dans les logs ». Deux niveaux de preuve sur tout le parcours (autorisation, rejeu,
 * conflit, erreurs de validation, OTP faux, rejeu, OTP juste, capture, annulation, remboursement) :
 * <ul>
 *   <li>événements BRUTS (appender branché sur le logger racine, avant le convertisseur de masquage de
 *       commons) : le code ne journalise jamais ces données, il ne compte pas sur le masquage ;</li>
 *   <li>sortie console réelle (CapturedOutput) : rien n'apparaît non plus après mise en forme.</li>
 * </ul>
 */
@ExtendWith(OutputCaptureExtension.class)
class SensitiveDataLoggingIntegrationTest extends PostgresIntegrationTest {

    private static final Pattern OTP_IN_SMS = Pattern.compile("code de paiement est (\\d{6})");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbc;

    private IssuerFixtures fixtures;
    private ListAppender<ILoggingEvent> appender;
    private Logger root;

    @BeforeEach
    void attachAppender() {
        fixtures = new IssuerFixtures(mvc, objectMapper);
        root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
    }

    @AfterEach
    void detachAppender() {
        root.detachAppender(appender);
        appender.stop();
    }

    @Test
    void no_pan_cvv_or_otp_is_ever_logged_during_a_full_payment_journey(CapturedOutput output) throws Exception {
        IssuedCard card = fixtures.cardWithBalance(200_000);
        List<String> otps = new ArrayList<>();

        // Paiement en magasin, rejeu, conflit d'idempotence
        UUID pos = UUID.randomUUID();
        String posBody = authorizationBody(pos, card, 3_000, "POS");
        fixtures.authorize(pos, posBody).andExpect(jsonPath("$.status").value("AUTORISEE"));
        fixtures.authorize(pos, posBody).andExpect(status().isOk());
        fixtures.authorize(pos, authorizationBody(pos, card, 4_000, "POS")).andExpect(status().isConflict());

        // Requêtes invalides qui contiennent le PAN : validation, montant décimal, carte inconnue, CVV faux
        UUID invalid = UUID.randomUUID();
        fixtures.authorize(invalid, authorizationBody(invalid, card.pan(), null, card.expiryMonth(),
                card.expiryYear(), 1_000, "ECOMMERCE")).andExpect(status().isBadRequest());
        fixtures.authorize(invalid, authorizationBody(invalid, card, 1_000, "POS").replace("\"amount\":1000",
                "\"amount\":10.5")).andExpect(status().isBadRequest());
        String unknownPan = "4532109999999996";
        fixtures.authorize(invalid, authorizationBody(invalid, unknownPan, "123", 1, 2030, 1_000, "POS"))
                .andExpect(status().isBadRequest());
        UUID badCvv = UUID.randomUUID();
        fixtures.authorize(badCvv, authorizationBody(badCvv, card.pan(), card.cvv().equals("000") ? "111" : "000",
                card.expiryMonth(), card.expiryYear(), 1_000, "POS"))
                .andExpect(jsonPath("$.declineCode").value("FRAUDE_SUSPECTEE"));

        // Paiement en ligne : OTP faux, le même renvoyé, OTP juste
        UUID online = UUID.randomUUID();
        fixtures.authorize(online, card, 5_000, "ECOMMERCE").andExpect(jsonPath("$.status").value("EN_ATTENTE"));
        otps.add(latestOtp(card));
        String wrong = otps.get(0).equals("000000") ? "111111" : "000000";
        fixtures.verifyOtp(online, wrong).andExpect(jsonPath("$.otpAttemptsRemaining").value(2));
        fixtures.verifyOtp(online, wrong).andExpect(jsonPath("$.otpAttemptsRemaining").value(2));
        fixtures.verifyOtp(online, otps.get(0)).andExpect(jsonPath("$.status").value("AUTORISEE"));
        fixtures.verifyOtp(online, "12345").andExpect(status().isBadRequest());

        // Suite du paiement en magasin, paiement par référence, annulation
        fixtures.capture(pos, 3_000).andExpect(status().isOk());
        fixtures.refund(UUID.randomUUID(), pos, 1_000).andExpect(status().isOk());
        fixtures.cancel(UUID.randomUUID(), online).andExpect(status().isOk());
        String cardRef = jdbc.queryForObject("SELECT card_ref FROM cards WHERE id = ?", String.class, card.cardId());
        UUID wallet = UUID.randomUUID();
        fixtures.authorize(wallet, walletBody(wallet, cardRef, 2_000))
                .andExpect(jsonPath("$.status").value("AUTORISEE"));
        mvc.perform(get("/api/issuer/authorizations/" + wallet).with(switchClient())).andExpect(status().isOk());

        List<String> raw = rawEvents();
        assertThat(raw).isNotEmpty();
        assertThat(raw).anyMatch(line -> line.contains(card.pan().substring(0, 6) + "******"));
        Pattern cvvLeak = Pattern.compile("(?i)cvv\\W{0,4}" + card.cvv() + "(?!\\d)");
        for (String line : raw) {
            assertThat(line).doesNotContain(card.pan()).doesNotContain(unknownPan);
            assertThat(cvvLeak.matcher(line).find()).as("CVV dans : %s", line).isFalse();
            otps.forEach(otp -> assertThat(line).doesNotContain(otp));
        }

        String console = output.getAll();
        assertThat(console).doesNotContain(card.pan()).doesNotContain(unknownPan);
        assertThat(cvvLeak.matcher(console).find()).isFalse();
        otps.forEach(otp -> assertThat(console).doesNotContain(otp));

        assertNothingInClearInDatabase(card, otps, List.of(pos, badCvv, online, wallet));
    }

    /**
     * Toutes les tables, BYTEA compris (PostgreSQL les écrit en hexadécimal). Le PAN est cherché partout ; l'OTP et le
     * CVV, trop courts pour être cherchés dans les lignes des autres tests, dans celles de ce parcours.
     */
    private void assertNothingInClearInDatabase(IssuedCard card, List<String> otps, List<UUID> transactions) {
        List<String> tables = jdbc.queryForList("SELECT table_name FROM information_schema.tables "
                + "WHERE table_schema = 'public' AND table_type = 'BASE TABLE'", String.class);
        assertThat(tables).contains("idempotency_records", "notifications", "authorizations", "cards");
        // Un champ JSON "cvv" (guillemets doublés par t::text), ou sa valeur ; pas le code INVALID_CVV
        Pattern cvvStored = Pattern.compile("(?i)\"cvv\"+\\s*:|cvv\\W{0,6}" + card.cvv() + "(?!\\d)");
        int journeyRows = 0;
        for (String table : tables) {
            for (String row : jdbc.queryForList("SELECT t::text FROM " + table + " t", String.class)) {
                assertThat(row).as(table).doesNotContain(card.pan()).doesNotContain(hex(card.pan()));
                if (transactions.stream().anyMatch(id -> row.contains(id.toString()))) {
                    journeyRows++;
                    otps.forEach(otp -> assertThat(row).as(table).doesNotContain(otp).doesNotContain(hex(otp)));
                    assertThat(cvvStored.matcher(row).find()).as("CVV dans %s", table).isFalse();
                }
            }
        }
        assertThat(journeyRows).isPositive();
    }

    private static String hex(String clear) {
        return HexFormat.of().formatHex(clear.getBytes(StandardCharsets.US_ASCII));
    }

    /** Message mis en forme, arguments, MDC et exceptions (avec leurs causes) de chaque événement brut. */
    private List<String> rawEvents() {
        List<String> lines = new ArrayList<>();
        for (ILoggingEvent event : appender.list) {
            StringBuilder line = new StringBuilder(event.getFormattedMessage());
            if (event.getArgumentArray() != null) {
                for (Object argument : event.getArgumentArray()) {
                    line.append(" | ").append(argument);
                }
            }
            line.append(" | ").append(event.getMDCPropertyMap());
            for (IThrowableProxy t = event.getThrowableProxy(); t != null; t = t.getCause()) {
                line.append(" | ").append(t.getClassName()).append(": ").append(t.getMessage());
            }
            lines.add(line.toString());
        }
        return lines;
    }

    private String latestOtp(IssuedCard card) throws Exception {
        String body = mvc.perform(get("/api/issuer/notifications").with(client(card.userId())))
                .andReturn().getResponse().getContentAsString();
        Matcher matcher = OTP_IN_SMS.matcher(fixtures.json(body).at("/content/0/message").asText());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }
}

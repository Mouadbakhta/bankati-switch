package com.cartati.issuer.web;

import static com.cartati.issuer.support.IssuerFixtures.authorizationBody;
import static com.cartati.issuer.support.TestJwt.client;
import static com.cartati.issuer.support.TestJwt.service;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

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
 * conflit, erreurs de validation, OTP faux, renvoi, OTP juste) :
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
                card.expiryYear(), 1_000, "POS")).andExpect(status().isBadRequest());
        fixtures.authorize(invalid, authorizationBody(invalid, card, 1_000, "POS").replace("\"amount\":1000",
                "\"amount\":10.5")).andExpect(status().isBadRequest());
        String unknownPan = "4532109999999999";
        fixtures.authorize(invalid, authorizationBody(invalid, unknownPan, "123", 1, 2030, 1_000, "POS"))
                .andExpect(status().isNotFound());
        UUID badCvv = UUID.randomUUID();
        fixtures.authorize(badCvv, authorizationBody(badCvv, card.pan(), card.cvv().equals("000") ? "111" : "000",
                card.expiryMonth(), card.expiryYear(), 1_000, "POS"))
                .andExpect(jsonPath("$.refusalCode").value("FRAUDE_SUSPECTEE"));

        // Paiement en ligne : OTP faux, renvoi, OTP juste
        UUID online = UUID.randomUUID();
        fixtures.authorize(online, card, 5_000, "ECOMMERCE").andExpect(jsonPath("$.status").value("EN_ATTENTE"));
        otps.add(latestOtp(card));
        verify(online, otps.get(0).equals("000000") ? "111111" : "000000")
                .andExpect(jsonPath("$.otpAttemptsLeft").value(2));
        mvc.perform(post("/api/issuer/otp/challenge").with(service()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"" + online + "\"}")).andExpect(status().isOk());
        otps.add(latestOtp(card));
        verify(online, otps.get(1)).andExpect(jsonPath("$.status").value("AUTORISEE"));
        verify(online, "12345").andExpect(status().isBadRequest());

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

    private ResultActions verify(UUID transactionId, String otp) throws Exception {
        return mvc.perform(post("/api/issuer/otp/verify").with(service()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"transactionId\":\"" + transactionId + "\",\"otp\":\"" + otp + "\"}"));
    }

    private String latestOtp(IssuedCard card) throws Exception {
        String body = mvc.perform(get("/api/issuer/notifications").with(client(card.userId())))
                .andReturn().getResponse().getContentAsString();
        Matcher matcher = OTP_IN_SMS.matcher(fixtures.json(body).at("/content/0/message").asText());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }
}

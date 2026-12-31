package com.cartati.issuer.support;

import static com.cartati.issuer.support.TestJwt.agent;
import static com.cartati.issuer.support.TestJwt.switchClient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Mise en place par l'API : porteur, compte alimenté, carte émise (seul moment où PAN et CVV sont connus). */
public final class IssuerFixtures {

    private static final String MERCHANT =
            "\"merchant\":{\"merchantId\":\"M-0001\",\"country\":\"MA\",\"categoryCode\":\"5411\"}";

    private final MockMvc mvc;
    private final ObjectMapper objectMapper;

    public IssuerFixtures(MockMvc mvc, ObjectMapper objectMapper) {
        this.mvc = mvc;
        this.objectMapper = objectMapper;
    }

    /** Carte émise et ses données sensibles, telles que le porteur les saisit. */
    public record IssuedCard(UUID cardId, UUID accountId, UUID userId, String pan, String cvv, int expiryMonth,
                             int expiryYear) {
    }

    /** Porteur + compte crédité de {@code balance} centimes + carte classique (plafonds par défaut ou donnés). */
    public IssuedCard cardWithBalance(long balance, Long dailyLimit, Long monthlyLimit) throws Exception {
        UUID userId = UUID.randomUUID();
        UUID accountId = openAccount(userId);
        if (balance > 0) {
            deposit(accountId, balance);
        }
        return issueCard(accountId, userId, dailyLimit, monthlyLimit);
    }

    public IssuedCard cardWithBalance(long balance) throws Exception {
        return cardWithBalance(balance, null, null);
    }

    /** Porteur ouvert par l'agent : son identifiant, son compte courant et son utilisateur. */
    public record Holder(UUID cardholderId, UUID currentAccountId, UUID userId) {
    }

    /** Porteur avec un compte courant crédité de {@code balance} centimes. */
    public Holder holder(long balance) throws Exception {
        UUID userId = UUID.randomUUID();
        String body = mvc.perform(post("/api/issuer/cardholders").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"firstName\":\"Yasmine\",\"lastName\":\"Berrada\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode created = json(body);
        Holder holder = new Holder(UUID.fromString(created.get("id").asText()),
                UUID.fromString(created.at("/accounts/0/id").asText()), userId);
        if (balance > 0) {
            deposit(holder.currentAccountId(), balance);
        }
        return holder;
    }

    /** Prépayée émise par l'agent pour ce porteur (niveau KYC donné, ou BASIC si null). */
    public IssuedCard prepaid(Holder holder, String kycLevel) throws Exception {
        String kyc = kycLevel == null ? "" : ",\"kycLevel\":\"" + kycLevel + "\"";
        String body = mvc.perform(post("/api/issuer/cards/prepaid").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cardholderId\":\"" + holder.cardholderId() + "\"" + kyc + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return issuedCard(json(body), holder.userId());
    }

    /** Recharge par l'appelant donné ({@code sourceAccountId} null : espèces). */
    public ResultActions topUp(UUID cardId, UUID topupId, long amount, UUID sourceAccountId,
                               RequestPostProcessor caller) throws Exception {
        String source = sourceAccountId == null ? "" : ",\"sourceAccountId\":\"" + sourceAccountId + "\"";
        return mvc.perform(post("/api/issuer/cards/" + cardId + "/topups").with(caller)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"topupId\":\"" + topupId + "\",\"amount\":" + amount + source + "}"));
    }

    public UUID openAccount(UUID userId) throws Exception {
        String body = mvc.perform(post("/api/issuer/cardholders").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + userId + "\",\"firstName\":\"Salma\",\"lastName\":\"Alaoui\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json(body).at("/accounts/0/id").asText());
    }

    public void deposit(UUID accountId, long amount) throws Exception {
        mvc.perform(post("/api/issuer/accounts/" + accountId + "/deposits").with(agent())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"depositId\":\"" + UUID.randomUUID() + "\",\"amount\":" + amount + "}"))
                .andExpect(status().isCreated());
    }

    public IssuedCard issueCard(UUID accountId, UUID userId, Long dailyLimit, Long monthlyLimit) throws Exception {
        String limits = dailyLimit == null ? "" : ",\"dailyLimit\":" + dailyLimit + ",\"monthlyLimit\":" + monthlyLimit;
        String body = mvc.perform(post("/api/issuer/cards").with(agent()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + accountId + "\"" + limits + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return issuedCard(json(body), userId);
    }

    private static IssuedCard issuedCard(JsonNode issued, UUID userId) {
        return new IssuedCard(UUID.fromString(issued.at("/card/id").asText()),
                UUID.fromString(issued.at("/card/accountId").asText()), userId,
                issued.get("pan").asText(), issued.get("cvv").asText(), issued.at("/card/expiryMonth").asInt(),
                issued.at("/card/expiryYear").asInt());
    }

    /** Corps JSON d'une demande d'autorisation du switch. */
    public static String authorizationBody(UUID transactionId, IssuedCard card, long amount, String channel) {
        return authorizationBody(transactionId, card.pan(), card.cvv(), card.expiryMonth(), card.expiryYear(),
                amount, channel);
    }

    public static String authorizationBody(UUID transactionId, String pan, String cvv, int expiryMonth,
                                           int expiryYear, long amount, String channel) {
        String cvvField = cvv == null ? "" : ",\"cvv\":\"" + cvv + "\"";
        return "{\"transactionId\":\"" + transactionId + "\",\"amount\":" + amount + ",\"currency\":\"MAD\","
                + "\"channel\":\"" + channel + "\"," + MERCHANT + ",\"card\":{\"pan\":\"" + pan + "\",\"expiryMonth\":" + expiryMonth
                + ",\"expiryYear\":" + expiryYear + cvvField + "},\"requestedAt\":\"" + Instant.now() + "\"}";
    }

    public ResultActions authorize(UUID transactionId, IssuedCard card, long amount, String channel) throws Exception {
        return authorize(transactionId, authorizationBody(transactionId, card, amount, channel));
    }

    /** Corps d'un paiement WALLET : la carte est désignée par sa référence. */
    public static String walletBody(UUID transactionId, String cardRef, long amount) {
        return "{\"transactionId\":\"" + transactionId + "\",\"amount\":" + amount + ",\"currency\":\"MAD\","
                + "\"channel\":\"WALLET\"," + MERCHANT + ",\"cardRef\":\"" + cardRef + "\",\"requestedAt\":\""
                + Instant.now() + "\"}";
    }

    public ResultActions authorize(UUID transactionId, String body) throws Exception {
        return switchPost("", transactionId, body);
    }

    /** Code saisi par le porteur ; la clé d'idempotence est le transactionId pour tous les essais. */
    public ResultActions verifyOtp(UUID transactionId, String otp) throws Exception {
        return switchPost("/" + transactionId + "/otp", transactionId, "{\"otp\":\"" + otp + "\"}");
    }

    public ResultActions capture(UUID transactionId, long amount) throws Exception {
        return capture(UUID.randomUUID(), transactionId, amount);
    }

    public ResultActions capture(UUID operationId, UUID transactionId, long amount) throws Exception {
        return switchPost("/" + transactionId + "/capture", operationId,
                "{\"operationId\":\"" + operationId + "\",\"amount\":" + amount + "}");
    }

    public ResultActions cancel(UUID operationId, UUID transactionId) throws Exception {
        return switchPost("/" + transactionId + "/cancel", operationId, "{\"operationId\":\"" + operationId + "\"}");
    }

    public ResultActions refund(UUID operationId, UUID transactionId, long amount) throws Exception {
        return switchPost("/" + transactionId + "/refunds", operationId,
                "{\"operationId\":\"" + operationId + "\",\"amount\":" + amount + "}");
    }

    /** Demande du switch : ses identifiants et la clé d'idempotence. */
    private ResultActions switchPost(String path, UUID idempotencyKey, String body) throws Exception {
        return mvc.perform(post("/api/issuer/authorizations" + path).with(switchClient())
                .header("Idempotency-Key", idempotencyKey.toString())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Transaction autorisée puis capturée en totalité sur cette carte. */
    public UUID captured(IssuedCard card, long amount) throws Exception {
        UUID transactionId = UUID.randomUUID();
        authorize(transactionId, card, amount, "POS");
        capture(transactionId, amount).andExpect(status().isOk());
        return transactionId;
    }

    public JsonNode json(String body) throws Exception {
        return objectMapper.readTree(body);
    }
}

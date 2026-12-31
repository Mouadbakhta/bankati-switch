package com.cartati.issuer.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.common.transaction.IllegalTransitionException;
import com.cartati.issuer.exception.AmountAboveAuthorizedException;
import com.cartati.issuer.exception.RefundExceedsCapturedException;

/**
 * Décision d'autorisation de l'émetteur, identifiée par le {@code transactionId} généré par l'acquéreur (clé
 * primaire = idempotence). Elle naît EN_ATTENTE et chaque changement de statut passe par
 * {@link TransactionStatus#transitionTo} (409 TRANSITION_INTERDITE sinon). La réponse envoyée au switch est
 * reconstruite à partir de ces colonnes : une demande rejouée reçoit exactement la même décision.
 */
@Entity
@Table(name = "authorizations")
public class Authorization {

    @Id
    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "card_id", updatable = false)
    private UUID cardId;

    @Column(name = "account_id", updatable = false)
    private UUID accountId;

    @Column(name = "masked_pan", nullable = false, length = 19, updatable = false)
    private String maskedPan;

    @Column(nullable = false, updatable = false)
    private long amount;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private Channel channel;

    @Column(name = "merchant_id", nullable = false, length = 64, updatable = false)
    private String merchantId;

    @Column(name = "merchant_name", length = 120, updatable = false)
    private String merchantName;

    @Column(name = "merchant_country", length = 2, updatable = false)
    private String merchantCountry;

    @Column(name = "request_hash", nullable = false, length = 64, updatable = false)
    private String requestHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private TransactionStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "refusal_code", length = 30)
    private RefusalCode refusalCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "pending_reason", length = 30)
    private PendingReason pendingReason;

    @Column(name = "authorization_code", length = 6)
    private String authorizationCode;

    @Column(name = "captured_amount", nullable = false)
    private long capturedAmount;

    @Column(name = "refunded_amount", nullable = false)
    private long refundedAmount;

    @Column(name = "captured_at")
    private Instant capturedAt;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "responded_at", nullable = false)
    private Instant respondedAt;

    @Version
    private Long version;

    protected Authorization() {
        // requis par JPA
    }

    /** Demande reçue, décrite sans le PAN (seulement sa forme masquée). */
    public record Request(UUID transactionId, Money amount, String currency, Channel channel, String merchantId,
                          String merchantName, String merchantCountry, String maskedPan, String requestHash,
                          Instant requestedAt) {
    }

    /** Nouvelle autorisation EN_ATTENTE sur une carte connue. */
    public static Authorization create(Request request, Card card, Instant now) {
        Authorization authorization = fromRequest(request, now);
        authorization.cardId = card.getId();
        authorization.accountId = card.getAccountId();
        return authorization;
    }

    /** Demande arrivée après son reversal : enregistrée REFUSEE, sans carte ni débit. */
    public static Authorization tombstoned(Request request, RefusalCode code, Instant now) {
        Authorization authorization = fromRequest(request, now);
        authorization.refuse(code, now);
        return authorization;
    }

    private static Authorization fromRequest(Request request, Instant now) {
        Objects.requireNonNull(request, "request");
        if (!request.amount().isPositive()) {
            throw new IllegalArgumentException("Le montant d'une autorisation est strictement positif");
        }
        Authorization authorization = new Authorization();
        authorization.transactionId = Objects.requireNonNull(request.transactionId(), "transactionId");
        authorization.maskedPan = Objects.requireNonNull(request.maskedPan(), "maskedPan");
        authorization.amount = request.amount().toCents();
        authorization.currency = request.currency();
        authorization.channel = Objects.requireNonNull(request.channel(), "channel");
        authorization.merchantId = request.merchantId();
        authorization.merchantName = request.merchantName();
        authorization.merchantCountry = request.merchantCountry();
        authorization.requestHash = request.requestHash();
        authorization.requestedAt = request.requestedAt().truncatedTo(ChronoUnit.MICROS);
        authorization.status = TransactionStatus.EN_ATTENTE;
        authorization.createdAt = now.truncatedTo(ChronoUnit.MICROS);
        authorization.respondedAt = authorization.createdAt;
        return authorization;
    }

    /** Provision posée : EN_ATTENTE → AUTORISEE. */
    public void authorize(String code, Instant now) {
        status = status.transitionTo(TransactionStatus.AUTORISEE);
        authorizationCode = Objects.requireNonNull(code, "code");
        pendingReason = null;
        respondedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** EN_ATTENTE → REFUSEE, avec le code de refus commun. */
    public void refuse(RefusalCode code, Instant now) {
        status = status.transitionTo(TransactionStatus.REFUSEE);
        refusalCode = Objects.requireNonNull(code, "code");
        pendingReason = null;
        respondedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Reversal ou annulation : EN_ATTENTE (OTP non saisi) ou AUTORISEE → ANNULEE. La provision éventuelle est
     * libérée par l'appelant, dans la même transaction.
     */
    public void cancel(Instant now) {
        status = status.transitionTo(TransactionStatus.ANNULEE);
        pendingReason = null;
        respondedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /**
     * Capture : AUTORISEE → CAPTUREE, pour un montant inférieur ou égal au montant autorisé (une seule capture).
     * La provision est consommée et le reliquat libéré par l'appelant, dans la même transaction.
     *
     * @return le reliquat de provision à libérer (éventuellement zéro)
     */
    public Money capture(Money captured, Instant now) {
        Objects.requireNonNull(captured, "captured");
        if (!captured.isPositive()) {
            throw new IllegalArgumentException("Le montant capturé est strictement positif");
        }
        if (captured.isGreaterThan(getAmount())) {
            throw new AmountAboveAuthorizedException("Capture de " + captured + " MAD refusée : seuls "
                    + getAmount() + " MAD ont été autorisés");
        }
        status = status.transitionTo(TransactionStatus.CAPTUREE);
        capturedAmount = captured.toCents();
        capturedAt = now.truncatedTo(ChronoUnit.MICROS);
        return getAmount().minus(captured);
    }

    /**
     * Remboursement de {@code refund} : la somme des remboursements reste ≤ montant capturé (sinon 422
     * REMBOURSEMENT_EXCESSIF). Total atteint : CAPTUREE → REMBOURSEE ; partiel : reste CAPTUREE. L'appelant tient
     * le verrou du transactionId et crédite le compte dans la même transaction.
     */
    public void refund(Money refund, Instant now) {
        Objects.requireNonNull(refund, "refund");
        if (!refund.isPositive()) {
            throw new IllegalArgumentException("Le montant remboursé est strictement positif");
        }
        if (status != TransactionStatus.CAPTUREE && status != TransactionStatus.REMBOURSEE) {
            throw new IllegalTransitionException(status, TransactionStatus.REMBOURSEE);
        }
        Money total = getRefundedAmount().plus(refund);
        if (total.isGreaterThan(getCapturedAmount())) {
            throw new RefundExceedsCapturedException("Remboursement de " + refund + " MAD refusé : déjà "
                    + getRefundedAmount() + " MAD remboursés sur " + getCapturedAmount() + " MAD capturés");
        }
        refundedAmount = total.toCents();
        if (refundedAmount == capturedAmount) {
            status = status.transitionTo(TransactionStatus.REMBOURSEE);
        }
        respondedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** Vrai si la transaction a été capturée (CAPTUREE, ou REMBOURSEE ensuite). */
    public boolean isCaptured() {
        return capturedAt != null;
    }

    /** Paiement en ligne : reste EN_ATTENTE jusqu'à la vérification de l'OTP (aucune provision posée). */
    public void awaitOtp(Instant now) {
        if (status != TransactionStatus.EN_ATTENTE) {
            throw new IllegalStateException("Seule une autorisation EN_ATTENTE peut attendre un OTP");
        }
        pendingReason = PendingReason.OTP_REQUIRED;
        respondedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    public boolean isAwaitingOtp() {
        return status == TransactionStatus.EN_ATTENTE && pendingReason == PendingReason.OTP_REQUIRED;
    }

    /** Vrai si la demande rejouée est la même que celle enregistrée (sinon 409 IDEMPOTENCY_CONFLICT). */
    public boolean isSameRequest(String otherRequestHash) {
        return requestHash.equals(otherRequestHash);
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public UUID getCardId() {
        return cardId;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getMaskedPan() {
        return maskedPan;
    }

    public Money getAmount() {
        return Money.ofCents(amount);
    }

    public String getCurrency() {
        return currency;
    }

    public Channel getChannel() {
        return channel;
    }

    public String getMerchantId() {
        return merchantId;
    }

    public String getMerchantName() {
        return merchantName;
    }

    public String getMerchantCountry() {
        return merchantCountry;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public RefusalCode getRefusalCode() {
        return refusalCode;
    }

    public PendingReason getPendingReason() {
        return pendingReason;
    }

    public String getAuthorizationCode() {
        return authorizationCode;
    }

    public Money getCapturedAmount() {
        return Money.ofCents(capturedAmount);
    }

    public Money getRefundedAmount() {
        return Money.ofCents(refundedAmount);
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getRespondedAt() {
        return respondedAt;
    }

    @Override
    public String toString() {
        return "Authorization[" + transactionId + ", " + maskedPan + ", " + status + "]";
    }
}

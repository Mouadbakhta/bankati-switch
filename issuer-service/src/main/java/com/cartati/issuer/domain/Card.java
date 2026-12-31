package com.cartati.issuer.domain;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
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
import com.cartati.issuer.exception.CardClosedException;
import com.cartati.issuer.exception.DefinitiveOppositionException;
import com.cartati.issuer.exception.InvalidLimitsException;
import com.cartati.issuer.exception.UnsupportedCardOperationException;

/**
 * Carte émise (classique, prépayée ou virtuelle). Le PAN complet n'est présent que chiffré ({@code panEncrypted}) ; l'entité n'expose ni le PAN ni
 * le CVV. Règles métier (opposition, plafonds, expiration) portées ici ; {@code @Version} protège les
 * modifications concurrentes (deux changements de plafonds simultanés : le second reçoit 409).
 */
@Entity
@Table(name = "cards")
public class Card {

    private static final int CARD_REF_BYTES = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    @Id
    private UUID id;

    @Column(name = "card_ref", nullable = false, length = 35, updatable = false, unique = true)
    private String cardRef;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "cardholder_id", nullable = false, updatable = false)
    private UUID cardholderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "card_type", nullable = false, length = 20, updatable = false)
    private CardType type;

    @Column(name = "pan_encrypted", nullable = false, updatable = false)
    private byte[] panEncrypted;

    @Column(name = "pan_hash", nullable = false, length = 64, updatable = false, unique = true)
    private String panHash;

    @Column(name = "masked_pan", nullable = false, length = 19, updatable = false)
    private String maskedPan;

    @Column(name = "cvv_hash", nullable = false, length = 64, updatable = false)
    private String cvvHash;

    @Column(name = "expiry_month", nullable = false, updatable = false)
    private int expiryMonth;

    @Column(name = "expiry_year", nullable = false, updatable = false)
    private int expiryYear;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CardStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "block_reason", length = 20)
    private BlockReason blockReason;

    @Column(name = "blocked_at")
    private Instant blockedAt;

    @Column(name = "daily_limit", nullable = false)
    private long dailyLimit;

    @Column(name = "monthly_limit", nullable = false)
    private long monthlyLimit;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "closed_at")
    private Instant closedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "virtual_usage", length = 20, updatable = false)
    private VirtualUsage virtualUsage;

    @Column(name = "valid_until", updatable = false)
    private Instant validUntil;

    @Column(name = "max_amount", updatable = false)
    private Long maxAmount;

    @Column(name = "allowed_merchant_id", length = 64, updatable = false)
    private String allowedMerchantId;

    @Version
    private Long version;

    protected Card() {
        // requis par JPA
    }

    /** Données protégées d'une carte, préparées par le service (le PAN clair ne rentre jamais dans l'entité). */
    public record ProtectedPan(byte[] encrypted, String hash, String masked, String cvvHash) {
    }

    public static Card issueClassic(UUID accountId, UUID cardholderId, ProtectedPan pan, YearMonth expiry,
                                    Money dailyLimit, Money monthlyLimit) {
        return issue(CardType.CLASSIC, accountId, cardholderId, pan, expiry, dailyLimit, monthlyLimit);
    }

    /** Prépayée : la carte débite son propre compte PREPAID (pas de découvert : la provision exige le disponible). */
    public static Card issuePrepaid(UUID prepaidAccountId, UUID cardholderId, ProtectedPan pan, YearMonth expiry,
                                    Money dailyLimit, Money monthlyLimit) {
        return issue(CardType.PREPAID, prepaidAccountId, cardholderId, pan, expiry, dailyLimit, monthlyLimit);
    }

    /**
     * Virtuelle temporaire sur un compte de financement : valable jusqu'à {@code validUntil} (la date
     * d'expiration imprimée est son mois), montant maximum cumulé {@code maxAmount}, commerçant unique facultatif.
     * Les plafonds jour/mois valent le montant maximum (pour l'affichage) ; c'est le cumul sur la vie de la carte
     * qui est contrôlé.
     */
    public static Card issueVirtual(UUID fundingAccountId, UUID cardholderId, ProtectedPan pan, VirtualUsage usage,
                                    Instant validUntil, Money maxAmount, String allowedMerchantId) {
        Objects.requireNonNull(usage, "usage");
        Objects.requireNonNull(validUntil, "validUntil");
        if (maxAmount == null || !maxAmount.isPositive()) {
            throw new InvalidLimitsException("Le montant maximum d'une carte virtuelle est strictement positif");
        }
        Instant until = validUntil.truncatedTo(ChronoUnit.MICROS);
        Card card = issue(CardType.VIRTUAL, fundingAccountId, cardholderId, pan,
                YearMonth.from(until.atZone(ZoneOffset.UTC)), maxAmount, maxAmount);
        card.virtualUsage = usage;
        card.validUntil = until;
        card.maxAmount = maxAmount.toCents();
        card.allowedMerchantId = allowedMerchantId == null || allowedMerchantId.isBlank() ? null : allowedMerchantId;
        return card;
    }

    private static Card issue(CardType type, UUID accountId, UUID cardholderId, ProtectedPan pan, YearMonth expiry,
                              Money dailyLimit, Money monthlyLimit) {
        validateLimits(dailyLimit, monthlyLimit);
        Card card = new Card();
        card.id = UUID.randomUUID();
        card.cardRef = newCardRef();
        card.accountId = Objects.requireNonNull(accountId);
        card.cardholderId = Objects.requireNonNull(cardholderId);
        card.type = type;
        card.panEncrypted = pan.encrypted().clone();
        card.panHash = pan.hash();
        card.maskedPan = pan.masked();
        card.cvvHash = pan.cvvHash();
        card.expiryMonth = expiry.getMonthValue();
        card.expiryYear = expiry.getYear();
        card.status = CardStatus.ACTIVE;
        card.dailyLimit = dailyLimit.toCents();
        card.monthlyLimit = monthlyLimit.toCents();
        card.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return card;
    }

    private static String newCardRef() {
        byte[] bytes = new byte[CARD_REF_BYTES];
        RANDOM.nextBytes(bytes);
        return "cr_" + HexFormat.of().formatHex(bytes);
    }

    /**
     * Blocage ou opposition. Idempotent : on garde toujours le motif le plus grave (une opposition définitive
     * remplace un blocage temporaire, jamais l'inverse).
     */
    public void block(BlockReason reason, Instant now) {
        Objects.requireNonNull(reason, "reason");
        requireNotClosed();
        if (status == CardStatus.BLOCKED && (blockReason.isDefinitive() || !reason.isDefinitive())) {
            return;
        }
        status = CardStatus.BLOCKED;
        blockReason = reason;
        blockedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    /** Levée d'un blocage temporaire. Une opposition (perte, vol) est définitive : 409 OPPOSITION_DEFINITIVE. */
    public void unblock() {
        requireNotClosed();
        if (status == CardStatus.ACTIVE) {
            return;
        }
        if (blockReason.isDefinitive()) {
            throw new DefinitiveOppositionException();
        }
        status = CardStatus.ACTIVE;
        blockReason = null;
        blockedAt = null;
    }

    /** Nouveaux plafonds : positifs, journalier ≤ mensuel, et dans les maximums de la banque. */
    public void changeLimits(Money daily, Money monthly, Money maxDaily, Money maxMonthly) {
        requireNotClosed();
        validateLimits(daily, monthly);
        if (daily.isGreaterThan(maxDaily) || monthly.isGreaterThan(maxMonthly)) {
            throw new InvalidLimitsException("Plafonds au-delà du maximum autorisé par la banque ("
                    + maxDaily + " MAD par jour, " + maxMonthly + " MAD par mois)");
        }
        dailyLimit = daily.toCents();
        monthlyLimit = monthly.toCents();
    }

    /**
     * Clôture définitive (prépayée dont le solde est remboursé, virtuelle révoquée). Possible depuis ACTIVE,
     * BLOCKED ou USED : une prépayée volée se clôture pour récupérer son argent. Le remboursement du solde est fait par l'appelant, dans la même
     * transaction.
     */
    public void close(Instant now) {
        requireNotClosed();
        if (type == CardType.CLASSIC) {
            throw new UnsupportedCardOperationException(
                    "Une carte classique ne se clôture pas : la bloquer ou la mettre en opposition");
        }
        status = CardStatus.CLOSED;
        closedAt = now.truncatedTo(ChronoUnit.MICROS);
    }

    public boolean isClosed() {
        return status == CardStatus.CLOSED;
    }

    private void requireNotClosed() {
        if (status == CardStatus.CLOSED) {
            throw new CardClosedException();
        }
    }

    /** Une carte est valable jusqu'au dernier jour de son mois d'expiration inclus. */
    public boolean isExpiredAt(YearMonth current) {
        return current.isAfter(getExpiry());
    }

    /**
     * Expiration à l'instant donné : une virtuelle l'est dès sa fin de validité atteinte (à la seconde), les
     * autres cartes après leur mois d'expiration (UTC).
     */
    public boolean isExpiredAt(Instant now) {
        if (type == CardType.VIRTUAL) {
            return !now.isBefore(validUntil);
        }
        return isExpiredAt(YearMonth.from(now.atZone(ZoneOffset.UTC)));
    }

    /** Virtuelle à usage unique déjà consommée par une autorisation accordée. */
    public boolean isUsed() {
        return status == CardStatus.USED;
    }

    public boolean isSingleUse() {
        return virtualUsage == VirtualUsage.SINGLE_USE;
    }

    /** Vrai si la carte est limitée à un commerçant et que {@code merchantId} n'est pas celui-là. */
    public boolean refusesMerchant(String merchantId) {
        return allowedMerchantId != null && !allowedMerchantId.equals(merchantId);
    }

    public boolean isBlocked() {
        return status == CardStatus.BLOCKED;
    }

    private static void validateLimits(Money daily, Money monthly) {
        if (daily == null || monthly == null || !daily.isPositive() || !monthly.isPositive()) {
            throw new InvalidLimitsException("Les plafonds doivent être strictement positifs");
        }
        if (daily.isGreaterThan(monthly)) {
            throw new InvalidLimitsException("Le plafond journalier ne peut pas dépasser le plafond mensuel");
        }
    }

    public UUID getId() {
        return id;
    }

    /** Référence de la carte hors de la banque (token-service, switch), à la place du PAN. */
    public String getCardRef() {
        return cardRef;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public UUID getCardholderId() {
        return cardholderId;
    }

    public CardType getType() {
        return type;
    }

    /** Copie défensive : le chiffré n'est modifiable par personne. */
    public byte[] getPanEncrypted() {
        return panEncrypted.clone();
    }

    public String getPanHash() {
        return panHash;
    }

    public String getMaskedPan() {
        return maskedPan;
    }

    public String getCvvHash() {
        return cvvHash;
    }

    public YearMonth getExpiry() {
        return YearMonth.of(expiryYear, expiryMonth);
    }

    public CardStatus getStatus() {
        return status;
    }

    public BlockReason getBlockReason() {
        return blockReason;
    }

    public Instant getBlockedAt() {
        return blockedAt;
    }

    public Money getDailyLimit() {
        return Money.ofCents(dailyLimit);
    }

    public Money getMonthlyLimit() {
        return Money.ofCents(monthlyLimit);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public VirtualUsage getVirtualUsage() {
        return virtualUsage;
    }

    public Instant getValidUntil() {
        return validUntil;
    }

    /** Montant maximum cumulé d'une virtuelle ; null pour les autres produits. */
    public Money getMaxAmount() {
        return maxAmount == null ? null : Money.ofCents(maxAmount);
    }

    public String getAllowedMerchantId() {
        return allowedMerchantId;
    }

    /** Jamais le PAN ni ses empreintes. */
    @Override
    public String toString() {
        return "Card[" + id + ", " + maskedPan + ", " + status + "]";
    }
}

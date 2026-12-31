package com.cartati.issuer.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.cartati.issuer.common.money.Money;

/**
 * Compte du porteur. Les soldes ({@code available}, {@code held}) sont en centimes et ne sont JAMAIS écrits par
 * JPA après la création ({@code updatable = false}) : ils ne changent que par les UPDATE conditionnels atomiques
 * d'{@link com.cartati.issuer.repository.AccountRepository}, accompagnés d'une écriture au ledger.
 * Pas de {@code @Version} : aucune modification de l'entité ne passe par Hibernate. Il en va de même du statut
 * (clôture) et du niveau KYC d'un compte prépayé : UPDATE conditionnels uniquement.
 */
@Entity
@Table(name = "accounts")
public class Account {

    public static final String CURRENCY = "MAD";

    @Id
    private UUID id;

    @Column(name = "cardholder_id", nullable = false, updatable = false)
    private UUID cardholderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 20, updatable = false)
    private AccountType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private AccountStatus status;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;

    /** Solde disponible, en centimes. */
    @Column(nullable = false, updatable = false)
    private long available;

    /** Provisions posées par les autorisations non encore capturées, en centimes. */
    @Column(nullable = false, updatable = false)
    private long held;

    /** Prépayée seulement : niveau KYC et plafond de solde (available + held) qu'une recharge ne peut dépasser. */
    @Enumerated(EnumType.STRING)
    @Column(name = "kyc_level", length = 20, updatable = false)
    private KycLevel kycLevel;

    @Column(name = "max_balance", updatable = false)
    private Long maxBalance;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Account() {
        // requis par JPA
    }

    /** Un compte s'ouvre toujours vide, en MAD : l'argent n'arrive que par un mouvement inscrit au ledger. */
    public static Account open(UUID cardholderId) {
        return newAccount(cardholderId, AccountType.CURRENT);
    }

    /** Compte d'une carte prépayée : vide, alimenté seulement par des recharges dans la limite de son plafond KYC. */
    public static Account openPrepaid(UUID cardholderId, KycLevel kycLevel, Money maxBalance) {
        if (kycLevel == null || maxBalance == null || !maxBalance.isPositive()) {
            throw new IllegalArgumentException("Une prépayée a un niveau KYC et un plafond strictement positif");
        }
        Account account = newAccount(cardholderId, AccountType.PREPAID);
        account.kycLevel = kycLevel;
        account.maxBalance = maxBalance.toCents();
        return account;
    }

    private static Account newAccount(UUID cardholderId, AccountType type) {
        Account account = new Account();
        account.id = UUID.randomUUID();
        account.cardholderId = cardholderId;
        account.type = type;
        account.status = AccountStatus.OPEN;
        account.currency = CURRENCY;
        account.available = 0;
        account.held = 0;
        account.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return account;
    }

    /** Compte courant ouvert : seul ce compte peut financer une recharge ou recevoir le solde d'une clôture. */
    public boolean isOpenCurrentAccount() {
        return type == AccountType.CURRENT && status == AccountStatus.OPEN;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCardholderId() {
        return cardholderId;
    }

    public AccountType getType() {
        return type;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public KycLevel getKycLevel() {
        return kycLevel;
    }

    /** Plafond de solde de la prépayée ; null pour un compte courant. */
    public Money getMaxBalance() {
        return maxBalance == null ? null : Money.ofCents(maxBalance);
    }

    public String getCurrency() {
        return currency;
    }

    public Money getAvailable() {
        return Money.ofCents(available);
    }

    public Money getHeld() {
        return Money.ofCents(held);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}

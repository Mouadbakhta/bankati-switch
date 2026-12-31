package com.cartati.issuer.domain;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** Client de la banque émettrice, rattaché à un utilisateur de user-service (même UUID que le claim sub du JWT). */
@Entity
@Table(name = "cardholders")
public class Cardholder {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false, unique = true, updatable = false)
    private UUID userId;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(name = "phone_number", length = 20)
    private String phoneNumber;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Agent ou administrateur qui a ouvert la relation (sub de son JWT). */
    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Version
    private Long version;

    protected Cardholder() {
        // requis par JPA
    }

    public static Cardholder create(UUID userId, String firstName, String lastName, String phoneNumber,
                                    UUID createdBy) {
        Cardholder cardholder = new Cardholder();
        cardholder.id = UUID.randomUUID();
        cardholder.userId = userId;
        cardholder.firstName = firstName;
        cardholder.lastName = lastName;
        cardholder.phoneNumber = phoneNumber;
        cardholder.createdBy = createdBy;
        cardholder.createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        return cardholder;
    }

    /** Vrai si l'utilisateur {@code userId} est ce porteur. */
    public boolean isOwnedBy(UUID userId) {
        return this.userId.equals(userId);
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getFirstName() {
        return firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}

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

/**
 * « SMS » envoyé au porteur (boîte simulée). Le message d'un OTP contient le code : il est chiffré en base et jamais
 * journalisé.
 */
@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    private UUID id;

    @Column(name = "cardholder_id", nullable = false, updatable = false)
    private UUID cardholderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "notification_type", nullable = false, length = 20, updatable = false)
    private NotificationType type;

    @Column(name = "transaction_id", updatable = false)
    private UUID transactionId;

    @Column(name = "message_encrypted", nullable = false, updatable = false)
    private byte[] encryptedMessage;

    @Column(name = "sent_at", nullable = false, updatable = false)
    private Instant sentAt;

    protected Notification() {
        // requis par JPA
    }

    public static Notification send(UUID cardholderId, NotificationType type, UUID transactionId,
                                    byte[] encryptedMessage, Instant now) {
        Notification notification = new Notification();
        notification.id = UUID.randomUUID();
        notification.cardholderId = Objects.requireNonNull(cardholderId, "cardholderId");
        notification.type = Objects.requireNonNull(type, "type");
        notification.transactionId = transactionId;
        notification.encryptedMessage = encryptedMessage.clone();
        notification.sentAt = now.truncatedTo(ChronoUnit.MICROS);
        return notification;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCardholderId() {
        return cardholderId;
    }

    public NotificationType getType() {
        return type;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public byte[] getEncryptedMessage() {
        return encryptedMessage.clone();
    }

    public Instant getSentAt() {
        return sentAt;
    }

    @Override
    public String toString() {
        return "Notification[" + id + ", " + type + ", " + transactionId + "]";
    }
}

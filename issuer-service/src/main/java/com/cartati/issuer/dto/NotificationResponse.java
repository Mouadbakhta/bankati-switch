package com.cartati.issuer.dto;

import java.time.Instant;
import java.util.UUID;

import com.cartati.issuer.domain.NotificationType;
import com.fasterxml.jackson.annotation.JsonInclude;

/** Contrat : Notification. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record NotificationResponse(UUID id, NotificationType type, UUID transactionId, String message,
                                   Instant sentAt) {

    /** Le message (qui peut contenir un OTP) n'apparaît jamais dans un log. */
    @Override
    public String toString() {
        return "NotificationResponse[" + id + ", " + type + "]";
    }
}

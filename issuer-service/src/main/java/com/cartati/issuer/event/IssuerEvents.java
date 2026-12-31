package com.cartati.issuer.event;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.kafka.CartatiTopics;
import com.cartati.issuer.common.kafka.OutboxWriter;
import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.config.IssuerProperties;

/** Événements de l'émetteur, écrits dans l'outbox DANS la transaction qui change l'autorisation. */
@Component
public class IssuerEvents {

    private final OutboxWriter outbox;
    private final String issuerId;

    public IssuerEvents(OutboxWriter outbox, IssuerProperties properties) {
        this.outbox = outbox;
        this.issuerId = properties.issuerId();
    }

    /**
     * Accusé d'un reversal pour le switch (y compris pour un doublon : le switch qui republie faute d'accusé doit
     * finir par en recevoir un).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reversalProcessed(UUID transactionId, ReversalResult result, TransactionStatus status,
                                  RefusalCode refusalCode, Long amount, String currency, Instant at) {
        outbox.enqueue(CartatiTopics.PAYMENT_STATUS, new PaymentStatusChanged(UUID.randomUUID(),
                PaymentStatusChanged.TYPE, transactionId, EventSource.ISSUER, status, refusalCode, result, issuerId,
                amount, currency, at));
    }
}

package com.cartati.issuer.web;

import java.util.UUID;

import org.springframework.http.ResponseEntity;

import com.cartati.issuer.common.web.TransactionContext;

/** Réponses 200 des opérations idempotentes de l'émetteur (contrat : en-têtes X-Transaction-Id, Idempotent-Replayed). */
final class Replay {

    private Replay() {
    }

    static <T> ResponseEntity<T> respond(T body, boolean replayed, UUID transactionId) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok().header(TransactionContext.HEADER, transactionId.toString());
        if (replayed) {
            builder.header(AccountController.IDEMPOTENT_REPLAYED, "true");
        }
        return builder.body(body);
    }
}

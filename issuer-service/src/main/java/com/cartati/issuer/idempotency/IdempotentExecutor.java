package com.cartati.issuer.idempotency;

import java.time.Clock;
import java.util.Optional;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.exception.IdempotencyConflictException;
import com.cartati.issuer.exception.RequestInProgressException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Idempotence des demandes du switch (contrat ABC, section 3.1). Dans la transaction de l'appelant : l'effet et la
 * réponse stockée sont validés ensemble, et une erreur annule les deux (la demande peut alors être renvoyée).
 */
@Component
public class IdempotentExecutor {

    private static final Logger log = LoggerFactory.getLogger(IdempotentExecutor.class);

    private final IdempotencyStore store;
    private final ObjectMapper json;
    private final Clock clock;

    public IdempotentExecutor(IdempotencyStore store, ObjectMapper json, Clock clock) {
        this.store = store;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param key         clé stockée ; jamais une donnée sensible en clair
     * @param requestHash empreinte de la demande : la même clé avec une autre empreinte est refusée
     * @param effect      traitement, exécuté seulement à la première réception ; son résultat devient le corps JSON
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public IdempotentResponse execute(IdempotentOperation operation, String key, String requestHash,
                                      Supplier<?> effect) {
        if (!store.tryLock(operation, key)) {
            throw new RequestInProgressException();
        }
        Optional<IdempotencyStore.StoredResponse> stored = store.find(operation, key);
        if (stored.isPresent()) {
            if (!stored.get().requestHash().equals(requestHash)) {
                throw new IdempotencyConflictException();
            }
            log.info("Demande {} déjà traitée : réponse rejouée", operation);
            return new IdempotentResponse(stored.get().status(), stored.get().body(), true);
        }
        String body = serialize(effect.get());
        store.save(operation, key, new IdempotencyStore.StoredResponse(requestHash, HttpStatus.OK.value(), body),
                clock.instant());
        return new IdempotentResponse(HttpStatus.OK.value(), body, false);
    }

    private String serialize(Object response) {
        try {
            return json.writeValueAsString(response);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Réponse non sérialisable", e);
        }
    }
}

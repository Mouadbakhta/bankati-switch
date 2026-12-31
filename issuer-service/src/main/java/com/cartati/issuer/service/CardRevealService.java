package com.cartati.issuer.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.crypto.PanCipher;
import com.cartati.issuer.domain.Card;
import com.cartati.issuer.dto.RevealedCardResponse;
import com.cartati.issuer.exception.ReauthenticationRequiredException;
import com.cartati.issuer.security.CurrentCaller;

/**
 * Affichage du PAN complet au porteur (CFL-86), seule exception à « PAN masqué partout » : réservé au
 * propriétaire de la carte, avec un JWT émis il y a moins de {@link #MAX_TOKEN_AGE} (l'app vient de redemander
 * le mot de passe). Chaque affichage est tracé dans le journal d'audit, avec le seul PAN masqué.
 */
@Service
@Transactional(readOnly = true)
public class CardRevealService {

    static final Duration MAX_TOKEN_AGE = Duration.ofSeconds(120);
    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    private final CardService cards;
    private final PanCipher panCipher;
    private final CurrentCaller caller;
    private final Clock clock;

    public CardRevealService(CardService cards, PanCipher panCipher, CurrentCaller caller, Clock clock) {
        this.cards = cards;
        this.panCipher = panCipher;
        this.caller = caller;
        this.clock = clock;
    }

    public RevealedCardResponse reveal(UUID cardId) {
        Instant issuedAt = caller.tokenIssuedAt().orElseThrow(ReauthenticationRequiredException::new);
        Instant now = clock.instant();
        if (issuedAt.isBefore(now.minus(MAX_TOKEN_AGE)) || issuedAt.isAfter(now.plusSeconds(30))) {
            throw new ReauthenticationRequiredException();
        }
        Card card = cards.accessibleCard(cardId);
        audit.info("PAN de la carte {} ({}) affiché à son porteur {}", card.getId(), card.getMaskedPan(),
                caller.userIdOrNull());
        return new RevealedCardResponse(card.getId(), panCipher.decrypt(card.getPanEncrypted()),
                card.getExpiry().getMonthValue(), card.getExpiry().getYear());
    }
}

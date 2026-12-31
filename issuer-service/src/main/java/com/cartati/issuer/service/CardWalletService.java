package com.cartati.issuer.service;

import java.time.Clock;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.cartati.issuer.domain.Card;
import com.cartati.issuer.domain.CardStatus;
import com.cartati.issuer.dto.WalletTokenResponse;
import com.cartati.issuer.exception.CardClosedException;
import com.cartati.issuer.exception.CardInactiveException;
import com.cartati.issuer.wallet.TokenServiceClient;

/**
 * Ajout d'une carte au portefeuille mobile (CFL-85) : le token-service reçoit la référence de la carte, son BIN et
 * ses 4 derniers chiffres, jamais le PAN, et renvoie un token. Pas de transaction : aucune écriture ici, et on ne garde
 * pas une connexion à la base pendant l'appel HTTP.
 */
@Service
public class CardWalletService {

    private static final Logger log = LoggerFactory.getLogger(CardWalletService.class);

    private final CardService cards;
    private final TokenServiceClient tokenService;
    private final Clock clock;

    public CardWalletService(CardService cards, TokenServiceClient tokenService, Clock clock) {
        this.cards = cards;
        this.tokenService = tokenService;
        this.clock = clock;
    }

    public WalletTokenResponse addToWallet(UUID cardId) {
        Card card = cards.accessibleCard(cardId);
        if (card.isClosed()) {
            throw new CardClosedException();
        }
        if (card.getStatus() != CardStatus.ACTIVE || card.isExpiredAt(clock.instant())) {
            throw new CardInactiveException("Seule une carte active peut être ajoutée au portefeuille");
        }
        TokenServiceClient.TokenView view = tokenService.provision(card);
        log.info("Carte {} ({}) ajoutée au portefeuille", card.getId(), card.getMaskedPan());
        return new WalletTokenResponse(view.token(), card.getId(), card.getMaskedPan(), view.status(),
                view.createdAt());
    }
}

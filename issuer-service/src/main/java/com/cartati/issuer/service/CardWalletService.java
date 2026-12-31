package com.cartati.issuer.service;

import java.time.Clock;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.cartati.issuer.crypto.PanCipher;
import com.cartati.issuer.domain.Card;
import com.cartati.issuer.domain.CardStatus;
import com.cartati.issuer.dto.WalletTokenResponse;
import com.cartati.issuer.exception.CardClosedException;
import com.cartati.issuer.exception.CardInactiveException;
import com.cartati.issuer.security.CurrentCaller;
import com.cartati.issuer.wallet.TokenServiceClient;

/**
 * Ajout d'une carte au portefeuille mobile (CFL-85) : l'émetteur, seul détenteur du PAN, le déchiffre et le
 * confie au token-service, qui renvoie un token. Pas de transaction : aucune écriture ici, et on ne garde pas une
 * connexion à la base pendant l'appel HTTP. Le PAN n'est jamais journalisé (seulement sa forme masquée).
 */
@Service
public class CardWalletService {

    private static final Logger log = LoggerFactory.getLogger(CardWalletService.class);

    private final CardService cards;
    private final PanCipher panCipher;
    private final TokenServiceClient tokenService;
    private final CurrentCaller caller;
    private final Clock clock;

    public CardWalletService(CardService cards, PanCipher panCipher, TokenServiceClient tokenService,
                             CurrentCaller caller, Clock clock) {
        this.cards = cards;
        this.panCipher = panCipher;
        this.tokenService = tokenService;
        this.caller = caller;
        this.clock = clock;
    }

    public WalletTokenResponse addToWallet(UUID cardId, String deviceId) {
        Card card = cards.accessibleCard(cardId);
        if (card.isClosed()) {
            throw new CardClosedException();
        }
        if (card.getStatus() != CardStatus.ACTIVE || card.isExpiredAt(clock.instant())) {
            throw new CardInactiveException("Seule une carte active peut être ajoutée au portefeuille");
        }
        TokenServiceClient.TokenView view = tokenService.provision(card.getId(), card.getCardholderId(),
                caller.userIdOrNull(), deviceId, panCipher.decrypt(card.getPanEncrypted()),
                card.getExpiry().getMonthValue(), card.getExpiry().getYear());
        log.info("Carte {} ({}) ajoutée au portefeuille de l'appareil {}", card.getId(), card.getMaskedPan(), deviceId);
        return new WalletTokenResponse(view.token(), card.getId(), deviceId, card.getMaskedPan(), view.status(),
                view.createdAt());
    }
}

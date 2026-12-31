package com.cartati.issuer.service;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.common.transaction.RefusalCode;
import com.cartati.issuer.common.transaction.TransactionStatus;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.Card;
import com.cartati.issuer.domain.CardType;
import com.cartati.issuer.domain.DeclineDetail;
import com.cartati.issuer.domain.Refusal;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.CardRepository;

/**
 * Règles de décision communes à l'autorisation directe et à la fin du 3D Secure (après l'OTP).
 * Toujours appelé dans la transaction de l'appelant (MANDATORY), avec la carte verrouillée : les contrôles et la
 * pose de la provision forment un tout atomique (une carte qui expire ou se bloque pendant la décision est vue).
 * <p>
 * Carte virtuelle : une virtuelle qui expire pendant un paiement (entre l'envoi de l'OTP et sa saisie, par
 * exemple) est refusée CARTE_EXPIREE à la décision, puisque l'expiration est relue dans la transaction qui pose la
 * provision ; une autorisation déjà accordée garde sa provision (annulation, reversal et capture restent possibles).
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class AuthorizationDecision {

    /** Statuts qui consomment les plafonds : l'argent a été (ou va être) dépensé. ANNULEE et REFUSEE non. */
    static final Set<TransactionStatus> SPENDING = EnumSet.of(TransactionStatus.AUTORISEE, TransactionStatus.CAPTUREE,
            TransactionStatus.REMBOURSEE);

    private final AuthorizationRepository authorizationRepository;
    private final CardRepository cardRepository;
    private final LedgerWriter ledgerWriter;
    private final AuthorizationCodeGenerator codeGenerator;
    private final Clock clock;

    public AuthorizationDecision(AuthorizationRepository authorizationRepository, CardRepository cardRepository,
                                 LedgerWriter ledgerWriter, AuthorizationCodeGenerator codeGenerator, Clock clock) {
        this.authorizationRepository = authorizationRepository;
        this.cardRepository = cardRepository;
        this.ledgerWriter = ledgerWriter;
        this.codeGenerator = codeGenerator;
        this.clock = clock;
    }

    /**
     * Contrôles de la carte, dans l'ordre du contrat : bloquée (ou clôturée), expirée (ou virtuelle à usage unique
     * déjà consommée), commerçant non autorisé par une virtuelle (FRAUDE_SUSPECTEE : son numéro sert ailleurs, il a
     * fui), plafonds (virtuelle : montant maximum cumulé ; autres : jour puis mois).
     * Le solde n'est PAS lu ici : il est contrôlé par l'UPDATE conditionnel de {@link #provision} (c'est aussi ce
     * qui interdit tout découvert sur une prépayée).
     */
    public Optional<Refusal> cardRefusal(Card card, Authorization authorization) {
        Money amount = authorization.getAmount();
        if (card.isBlocked() || card.isClosed()) {
            return Optional.of(Refusal.of(RefusalCode.CARTE_BLOQUEE));
        }
        Instant instant = clock.instant();
        if (card.isUsed() || card.isExpiredAt(instant)) {
            return Optional.of(Refusal.of(RefusalCode.CARTE_EXPIREE));
        }
        if (card.refusesMerchant(authorization.getMerchantId())) {
            return Optional.of(Refusal.fraud(DeclineDetail.MERCHANT_NOT_ALLOWED));
        }
        if (card.getType() == CardType.VIRTUAL) {
            return exceeds(card, card.getCreatedAt(), amount, card.getMaxAmount())
                    ? Optional.of(Refusal.of(RefusalCode.PLAFOND_DEPASSE)) : Optional.empty();
        }
        ZonedDateTime now = instant.atZone(ZoneOffset.UTC);
        Instant startOfDay = now.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant startOfMonth = now.toLocalDate().withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        if (exceeds(card, startOfDay, amount, card.getDailyLimit())
                || exceeds(card, startOfMonth, amount, card.getMonthlyLimit())) {
            return Optional.of(Refusal.of(RefusalCode.PLAFOND_DEPASSE));
        }
        return Optional.empty();
    }

    /**
     * Décision finale : contrôles de la carte, puis provision par UPDATE conditionnel atomique et mouvement HOLD.
     * Aucune ligne mise à jour = SOLDE_INSUFFISANT. L'autorisation sort AUTORISEE ou REFUSEE. Une virtuelle à usage
     * unique est consommée (USED) dans la même transaction que la provision qui l'utilise.
     */
    public void provision(Authorization authorization, Card card) {
        Optional<Refusal> refusal = cardRefusal(card, authorization);
        if (refusal.isPresent()) {
            authorization.refuse(refusal.get(), clock.instant());
            return;
        }
        boolean held = ledgerWriter.hold(card.getAccountId(), authorization.getAmount(),
                authorization.getTransactionId());
        if (held) {
            if (card.isSingleUse() && cardRepository.markUsed(card.getId()) != 1) {
                throw new IllegalStateException("Carte à usage unique " + card.getId() + " consommée en parallèle");
            }
            authorization.authorize(codeGenerator.next(), clock.instant());
        } else {
            authorization.refuse(Refusal.of(RefusalCode.SOLDE_INSUFFISANT), clock.instant());
        }
    }

    private boolean exceeds(Card card, Instant since, Money amount, Money limit) {
        Money used = Money.ofCents(authorizationRepository.sumAmountSince(card.getId(), since, SPENDING));
        return used.plus(amount).isGreaterThan(limit);
    }
}

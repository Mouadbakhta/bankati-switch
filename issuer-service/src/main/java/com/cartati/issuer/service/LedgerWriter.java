package com.cartati.issuer.service;

import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.common.money.Money;
import com.cartati.issuer.domain.Account;
import com.cartati.issuer.domain.AccountStatus;
import com.cartati.issuer.domain.LedgerEntry;
import com.cartati.issuer.domain.LedgerEntryType;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.CardClosedException;
import com.cartati.issuer.exception.InsufficientFundsException;
import com.cartati.issuer.exception.InvalidAccountException;
import com.cartati.issuer.exception.KycCeilingExceededException;
import com.cartati.issuer.exception.PendingHoldsException;
import com.cartati.issuer.repository.AccountClosure;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;

/**
 * Écritures qui changent un solde : l'UPDATE atomique du compte et le mouvement du ledger, dans UNE transaction.
 * Bean séparé de {@link DepositService} pour que {@code @Transactional} passe par le proxy Spring (jamais
 * d'appel interne) et que l'appelant puisse rattraper la violation d'unicité après le rollback.
 */
@Service
public class LedgerWriter {

    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerRepository;
    private final AccountClosure accountClosure;

    public LedgerWriter(AccountRepository accountRepository, LedgerEntryRepository ledgerRepository,
                        AccountClosure accountClosure) {
        this.accountRepository = accountRepository;
        this.ledgerRepository = ledgerRepository;
        this.accountClosure = accountClosure;
    }

    /**
     * Inscrit le versement puis crédite le compte. Le mouvement est inséré EN PREMIER : si la même requête est
     * traitée en parallèle, la seconde insertion attend la première sur l'index unique puis échoue
     * (DataIntegrityViolationException), et le compte n'est crédité qu'une fois.
     */
    @Transactional
    public LedgerEntry deposit(UUID accountId, Money amount, UUID depositId) {
        Account account = accountRepository.findById(accountId).orElseThrow(AccountNotFoundException::new);
        if (!account.isOpenCurrentAccount()) {
            // Une prépayée s'alimente par recharge (plafond KYC), jamais par versement
            throw new InvalidAccountException("Versement possible uniquement sur un compte courant ouvert");
        }
        LedgerEntry entry = ledgerRepository.saveAndFlush(LedgerEntry.deposit(accountId, amount, depositId));
        if (accountRepository.credit(accountId, amount.toCents()) != 1) {
            throw new InvalidAccountException("Versement possible uniquement sur un compte courant ouvert");
        }
        return entry;
    }

    /**
     * Recharge d'une prépayée, en espèces au guichet ({@code sourceAccountId} nul) ou depuis un compte courant.
     * Les mouvements sont insérés EN PREMIER (clé : topupId) : la même recharge traitée en parallèle échoue sur
     * l'index unique et ne crédite qu'une fois. La prépayée est créditée AVANT le débit du compte source : toutes
     * les opérations qui touchent les deux comptes (recharge, clôture) verrouillent la prépayée d'abord, donc
     * pas d'interblocage. Le moindre refus (plafond, solde source) annule toute la transaction.
     */
    @Transactional
    public LedgerEntry topUp(UUID prepaidAccountId, Money amount, UUID topupId, UUID sourceAccountId) {
        LedgerEntry entry = ledgerRepository.saveAndFlush(
                LedgerEntry.record(prepaidAccountId, LedgerEntryType.TOPUP, amount, topupId, null));
        if (accountRepository.topUp(prepaidAccountId, amount.toCents()) != 1) {
            throw topUpRefusal(prepaidAccountId, amount);
        }
        if (sourceAccountId != null) {
            ledgerRepository.saveAndFlush(
                    LedgerEntry.record(sourceAccountId, LedgerEntryType.TRANSFER_OUT, amount, topupId, null));
            if (accountRepository.debit(sourceAccountId, amount.toCents()) != 1) {
                throw new InsufficientFundsException();
            }
        }
        return entry;
    }

    /**
     * Clôture d'une prépayée : solde vidé et compte CLOSED en une instruction, puis le montant vidé est viré sur
     * le compte courant {@code refundAccountId} (TRANSFER_OUT / TRANSFER_IN, clé : cardId, donc une seule fois).
     * Rejoint la transaction de l'appelant (qui tient le verrou de la carte). Renvoie le montant remboursé.
     */
    @Transactional
    public Money closePrepaid(UUID prepaidAccountId, UUID cardId, UUID refundAccountId) {
        OptionalLong drained = accountClosure.drainAndClose(prepaidAccountId);
        if (drained.isEmpty()) {
            Account account = accountRepository.findById(prepaidAccountId).orElseThrow(AccountNotFoundException::new);
            throw account.getStatus() == AccountStatus.CLOSED ? new CardClosedException() : new PendingHoldsException();
        }
        Money refund = Money.ofCents(drained.getAsLong());
        if (refund.isPositive()) {
            ledgerRepository.saveAndFlush(
                    LedgerEntry.record(prepaidAccountId, LedgerEntryType.TRANSFER_OUT, refund, cardId, null));
            ledgerRepository.saveAndFlush(
                    LedgerEntry.record(refundAccountId, LedgerEntryType.TRANSFER_IN, refund, cardId, null));
            if (accountRepository.credit(refundAccountId, refund.toCents()) != 1) {
                throw new InvalidAccountException("Le compte de remboursement n'est pas un compte ouvert");
            }
        }
        return refund;
    }

    /** Raison d'une recharge refusée par l'UPDATE conditionnel (lue après coup, seulement pour l'erreur). */
    private RuntimeException topUpRefusal(UUID prepaidAccountId, Money amount) {
        Account account = accountRepository.findById(prepaidAccountId).orElseThrow(AccountNotFoundException::new);
        if (account.getStatus() == AccountStatus.CLOSED) {
            return new CardClosedException();
        }
        Money total = account.getAvailable().plus(account.getHeld());
        return new KycCeilingExceededException("Recharge de " + amount + " MAD refusée : le solde (" + total
                + " MAD) dépasserait le plafond " + account.getKycLevel() + " de " + account.getMaxBalance() + " MAD");
    }

    /**
     * Provision d'une autorisation : UPDATE conditionnel du compte puis mouvement HOLD (clé : transactionId).
     * Rejoint la transaction de l'appelant. Renvoie faux, sans rien écrire, si le disponible est insuffisant.
     */
    @Transactional
    public boolean hold(UUID accountId, Money amount, UUID transactionId) {
        if (accountRepository.hold(accountId, amount.toCents()) != 1) {
            return false;
        }
        ledgerRepository.saveAndFlush(LedgerEntry.record(accountId, LedgerEntryType.HOLD, amount, transactionId,
                transactionId));
        return true;
    }

    /**
     * Libération de la provision d'une autorisation : mouvement RELEASE (clé : transactionId, unique) puis UPDATE
     * conditionnel du compte. Rejoint la transaction de l'appelant (qui tient le verrou du transactionId).
     */
    @Transactional
    public void release(UUID accountId, Money amount, UUID transactionId) {
        ledgerRepository.saveAndFlush(LedgerEntry.record(accountId, LedgerEntryType.RELEASE, amount, transactionId,
                transactionId));
        if (accountRepository.release(accountId, amount.toCents()) != 1) {
            throw new IllegalStateException("Provision absente du compte pour la transaction " + transactionId);
        }
    }

    /**
     * Capture d'une autorisation : mouvement CAPTURE (montant capturé) et, si la capture est partielle, RELEASE du
     * reliquat (clés : transactionId, uniques), puis UPDATE conditionnel du compte qui consomme toute la provision.
     * Rejoint la transaction de l'appelant (qui tient le verrou du transactionId).
     */
    @Transactional
    public void capture(UUID accountId, Money held, Money captured, UUID transactionId) {
        Money released = held.minus(captured);
        ledgerRepository.saveAndFlush(LedgerEntry.record(accountId, LedgerEntryType.CAPTURE, captured, transactionId,
                transactionId));
        if (released.isPositive()) {
            ledgerRepository.saveAndFlush(LedgerEntry.record(accountId, LedgerEntryType.RELEASE, released,
                    transactionId, transactionId));
        }
        if (accountRepository.capture(accountId, held.toCents(), released.toCents()) != 1) {
            throw new IllegalStateException("Provision absente du compte pour la transaction " + transactionId);
        }
    }

    /**
     * Remboursement : mouvement REFUND (clé : refundId, unique) puis crédit du compte ouvert. Rejoint la
     * transaction de l'appelant (qui tient le verrou du transactionId).
     */
    @Transactional
    public void refund(UUID accountId, Money amount, UUID refundId, UUID transactionId) {
        ledgerRepository.saveAndFlush(LedgerEntry.record(accountId, LedgerEntryType.REFUND, amount, refundId,
                transactionId));
        if (accountRepository.credit(accountId, amount.toCents()) != 1) {
            throw new IllegalStateException("Compte " + accountId + " fermé : remboursement impossible");
        }
    }

    @Transactional(readOnly = true)
    public Optional<LedgerEntry> find(UUID operationId, LedgerEntryType type) {
        return ledgerRepository.findByOperationIdAndType(operationId, type);
    }
}

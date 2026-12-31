package com.cartati.issuer.service;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.domain.Account;
import com.cartati.issuer.domain.Cardholder;
import com.cartati.issuer.dto.AccountResponse;
import com.cartati.issuer.dto.CardholderResponse;
import com.cartati.issuer.dto.CreateCardholderRequest;
import com.cartati.issuer.dto.LedgerEntryResponse;
import com.cartati.issuer.dto.OperationResponse;
import com.cartati.issuer.dto.PageResponse;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.CardholderAlreadyExistsException;
import com.cartati.issuer.exception.CardholderNotFoundException;
import com.cartati.issuer.mapper.CardholderMapper;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.CardholderRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.security.CurrentCaller;

/**
 * Porteurs et comptes. Règle d'accès : l'agent et l'administrateur voient tout, un client ne voit que ses
 * propres données ; pour lui, la ressource d'un autre porteur n'existe pas (404, pas d'énumération).
 */
@Service
@Transactional(readOnly = true)
public class CardholderService {

    private static final Logger log = LoggerFactory.getLogger(CardholderService.class);

    private final CardholderRepository cardholderRepository;
    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerRepository;
    private final AuthorizationRepository authorizationRepository;
    private final CardholderMapper mapper;
    private final CurrentCaller caller;

    public CardholderService(CardholderRepository cardholderRepository, AccountRepository accountRepository,
                             LedgerEntryRepository ledgerRepository, AuthorizationRepository authorizationRepository,
                             CardholderMapper mapper, CurrentCaller caller) {
        this.cardholderRepository = cardholderRepository;
        this.accountRepository = accountRepository;
        this.ledgerRepository = ledgerRepository;
        this.authorizationRepository = authorizationRepository;
        this.mapper = mapper;
        this.caller = caller;
    }

    /** Ouvre la relation bancaire : le porteur et son compte courant (vide). */
    @Transactional
    public CardholderResponse create(CreateCardholderRequest request) {
        if (cardholderRepository.existsByUserId(request.userId())) {
            throw new CardholderAlreadyExistsException();
        }
        Cardholder cardholder = Cardholder.create(request.userId(), request.firstName(), request.lastName(),
                request.phoneNumber(), caller.userIdOrNull());
        Account account = Account.open(cardholder.getId());
        try {
            cardholderRepository.saveAndFlush(cardholder);
        } catch (DataIntegrityViolationException e) {
            // Deux créations simultanées pour le même utilisateur : la contrainte unique tranche
            throw new CardholderAlreadyExistsException();
        }
        accountRepository.save(account);
        log.info("Porteur {} ouvert pour l'utilisateur {}, compte {}", cardholder.getId(), request.userId(),
                account.getId());
        return mapper.toResponse(cardholder, List.of(account));
    }

    public CardholderResponse findById(UUID id) {
        Cardholder cardholder = cardholderRepository.findById(id).orElseThrow(CardholderNotFoundException::new);
        return toResponse(cardholder);
    }

    /** Le porteur correspondant à l'utilisateur connecté. */
    public CardholderResponse findMine() {
        UUID userId = caller.userIdOrNull();
        Cardholder cardholder = userId == null ? null : cardholderRepository.findByUserId(userId).orElse(null);
        if (cardholder == null) {
            throw new CardholderNotFoundException();
        }
        return toResponse(cardholder);
    }

    public AccountResponse findAccount(UUID accountId) {
        return mapper.toResponse(accessibleAccount(accountId));
    }

    public PageResponse<LedgerEntryResponse> ledger(UUID accountId, Pageable pageable) {
        Account account = accessibleAccount(accountId);
        return PageResponse.of(ledgerRepository.findByAccountId(account.getId(), pageable), mapper::toResponse);
    }

    /** Opérations de paiement du compte (écran « Opérations » de l'app porteur), mêmes droits que le compte. */
    public PageResponse<OperationResponse> operations(UUID accountId, Pageable pageable) {
        Account account = accessibleAccount(accountId);
        return PageResponse.of(authorizationRepository.findByAccountId(account.getId(), pageable), mapper::toOperation);
    }

    /** Le compte, s'il existe et si l'appelant y a droit ; sinon 404 COMPTE_INCONNU dans les deux cas. */
    Account accessibleAccount(UUID accountId) {
        Account account = accountRepository.findById(accountId).orElseThrow(AccountNotFoundException::new);
        if (caller.isBackOffice()) {
            return account;
        }
        UUID userId = caller.userIdOrNull();
        boolean owner = userId != null && cardholderRepository.findById(account.getCardholderId())
                .map(c -> c.isOwnedBy(userId)).orElse(false);
        if (!owner) {
            throw new AccountNotFoundException();
        }
        return account;
    }

    private CardholderResponse toResponse(Cardholder cardholder) {
        return mapper.toResponse(cardholder, accountRepository.findByCardholderIdOrderByCreatedAt(cardholder.getId()));
    }
}

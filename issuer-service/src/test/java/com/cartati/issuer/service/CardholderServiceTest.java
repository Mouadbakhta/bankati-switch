package com.cartati.issuer.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.cartati.issuer.domain.Account;
import com.cartati.issuer.domain.Cardholder;
import com.cartati.issuer.dto.CardholderResponse;
import com.cartati.issuer.dto.CreateCardholderRequest;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.CardholderAlreadyExistsException;
import com.cartati.issuer.mapper.CardholderMapper;
import com.cartati.issuer.repository.AccountRepository;
import com.cartati.issuer.repository.AuthorizationRepository;
import com.cartati.issuer.repository.CardholderRepository;
import com.cartati.issuer.repository.LedgerEntryRepository;
import com.cartati.issuer.security.CurrentCaller;

@ExtendWith(MockitoExtension.class)
class CardholderServiceTest {

    @Mock
    private CardholderRepository cardholderRepository;
    @Mock
    private AccountRepository accountRepository;
    @Mock
    private LedgerEntryRepository ledgerRepository;
    @Mock
    private AuthorizationRepository authorizationRepository;
    @Mock
    private CurrentCaller caller;

    private CardholderService service;

    @BeforeEach
    void setUp() {
        service = new CardholderService(cardholderRepository, accountRepository, ledgerRepository,
                authorizationRepository, new CardholderMapper(), caller);
    }

    @Test
    void opening_a_cardholder_creates_an_empty_mad_account() {
        UUID agentId = UUID.randomUUID();
        when(caller.userIdOrNull()).thenReturn(agentId);
        CreateCardholderRequest request = new CreateCardholderRequest(UUID.randomUUID(), "Sara", "Alaoui", null);

        CardholderResponse response = service.create(request);

        assertThat(response.userId()).isEqualTo(request.userId());
        assertThat(response.accounts()).singleElement().satisfies(account -> {
            assertThat(account.available()).isZero();
            assertThat(account.held()).isZero();
            assertThat(account.currency()).isEqualTo("MAD");
        });
        verify(accountRepository).save(any(Account.class));
    }

    @Test
    void a_user_can_only_be_a_cardholder_once() {
        UUID userId = UUID.randomUUID();
        when(cardholderRepository.existsByUserId(userId)).thenReturn(true);

        assertThatThrownBy(() -> service.create(new CreateCardholderRequest(userId, "A", "B", null)))
                .isInstanceOf(CardholderAlreadyExistsException.class);
        verify(cardholderRepository, never()).saveAndFlush(any());
    }

    @Test
    void a_client_does_not_see_the_account_of_another_cardholder() {
        Cardholder other = Cardholder.create(UUID.randomUUID(), "Autre", "Porteur", null, null);
        Account account = Account.open(other.getId());
        when(accountRepository.findById(account.getId())).thenReturn(Optional.of(account));
        when(cardholderRepository.findById(other.getId())).thenReturn(Optional.of(other));
        when(caller.isBackOffice()).thenReturn(false);
        when(caller.userIdOrNull()).thenReturn(UUID.randomUUID());

        assertThatThrownBy(() -> service.findAccount(account.getId()))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void a_client_sees_his_own_account() {
        UUID userId = UUID.randomUUID();
        Cardholder mine = Cardholder.create(userId, "Moi", "Porteur", null, null);
        Account account = Account.open(mine.getId());
        when(accountRepository.findById(account.getId())).thenReturn(Optional.of(account));
        when(cardholderRepository.findById(mine.getId())).thenReturn(Optional.of(mine));
        when(caller.isBackOffice()).thenReturn(false);
        when(caller.userIdOrNull()).thenReturn(userId);

        assertThat(service.findAccount(account.getId()).id()).isEqualTo(account.getId());
    }
}

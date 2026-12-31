package com.cartati.issuer.mapper;


import java.util.List;

import org.springframework.stereotype.Component;

import com.cartati.issuer.domain.Account;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.Cardholder;
import com.cartati.issuer.domain.LedgerEntry;
import com.cartati.issuer.dto.AccountResponse;
import com.cartati.issuer.dto.CardholderResponse;
import com.cartati.issuer.dto.DepositResponse;
import com.cartati.issuer.dto.LedgerEntryResponse;
import com.cartati.issuer.dto.OperationResponse;

/** Entités vers DTO : les entités ne sortent jamais des services. Montants convertis en centimes. */
@Component
public class CardholderMapper {

    public CardholderResponse toResponse(Cardholder cardholder, List<Account> accounts) {
        return new CardholderResponse(cardholder.getId(), cardholder.getUserId(), cardholder.getFirstName(),
                cardholder.getLastName(), cardholder.getPhoneNumber(),
                accounts.stream().map(this::toResponse).toList(), cardholder.getCreatedAt());
    }

    public AccountResponse toResponse(Account account) {
        return new AccountResponse(account.getId(), account.getCardholderId(), account.getType(),
                account.getStatus(), account.getCurrency(), account.getAvailable().toCents(),
                account.getHeld().toCents(), account.getKycLevel(),
                account.getMaxBalance() == null ? null : account.getMaxBalance().toCents(), account.getCreatedAt());
    }

    public LedgerEntryResponse toResponse(LedgerEntry entry) {
        return new LedgerEntryResponse(entry.getId(), entry.getType(), entry.getAmount().toCents(),
                entry.getOperationId(), entry.getTransactionId(), entry.getCreatedAt());
    }

    public OperationResponse toOperation(Authorization a) {
        return new OperationResponse(a.getTransactionId(), OperationResponse.PAYMENT, a.getStatus(), a.getRefusalCode(),
                a.getPendingReason(), a.getAmount().toCents(), a.getCapturedAmount().toCents(),
                a.getRefundedAmount().toCents(), a.getCurrency(), a.getMerchantId(), a.getMerchantName(),
                a.getMaskedPan(), a.getCardId(), a.getChannel(), a.getCreatedAt(), a.getCapturedAt());
    }

    public DepositResponse toDepositResponse(LedgerEntry entry) {
        return new DepositResponse(entry.getOperationId(), entry.getAccountId(), entry.getAmount().toCents(),
                entry.getCreatedAt());
    }
}

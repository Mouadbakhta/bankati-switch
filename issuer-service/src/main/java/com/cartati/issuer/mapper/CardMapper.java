package com.cartati.issuer.mapper;

import org.springframework.stereotype.Component;

import com.cartati.issuer.domain.Card;
import com.cartati.issuer.dto.CardResponse;

@Component
public class CardMapper {

    public CardResponse toResponse(Card card) {
        return new CardResponse(card.getId(), card.getAccountId(), card.getCardholderId(), card.getType(),
                card.getMaskedPan(), card.getExpiry().getMonthValue(), card.getExpiry().getYear(), card.getStatus(),
                card.getBlockReason(), card.getBlockedAt(), card.getDailyLimit().toCents(),
                card.getMonthlyLimit().toCents(), card.getCreatedAt(), card.getClosedAt(), card.getVirtualUsage(),
                card.getValidUntil(), card.getMaxAmount() == null ? null : card.getMaxAmount().toCents(),
                card.getAllowedMerchantId());
    }
}

package com.cartati.issuer.service;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.domain.Cardholder;
import com.cartati.issuer.domain.Notification;
import com.cartati.issuer.dto.NotificationResponse;
import com.cartati.issuer.dto.PageResponse;
import com.cartati.issuer.mapper.AuthorizationMapper;
import com.cartati.issuer.repository.CardholderRepository;
import com.cartati.issuer.repository.NotificationRepository;
import com.cartati.issuer.security.CurrentCaller;

/** Boîte SMS simulée : le porteur connecté ne lit que ses propres messages. */
@Service
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final CardholderRepository cardholderRepository;
    private final AuthorizationMapper mapper;
    private final CurrentCaller caller;

    public NotificationService(NotificationRepository notificationRepository,
                               CardholderRepository cardholderRepository, AuthorizationMapper mapper,
                               CurrentCaller caller) {
        this.notificationRepository = notificationRepository;
        this.cardholderRepository = cardholderRepository;
        this.mapper = mapper;
        this.caller = caller;
    }

    /** Du plus récent au plus ancien ; un utilisateur sans relation bancaire a une boîte vide. */
    public PageResponse<NotificationResponse> mine(Pageable pageable) {
        UUID userId = caller.userIdOrNull();
        Page<Notification> notifications = (userId == null ? Optional.<Cardholder>empty()
                : cardholderRepository.findByUserId(userId))
                .map(c -> notificationRepository.findByCardholderId(c.getId(), pageable))
                .orElseGet(() -> Page.empty(pageable));
        return PageResponse.of(notifications, mapper::toResponse);
    }
}

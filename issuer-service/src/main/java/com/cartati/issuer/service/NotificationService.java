package com.cartati.issuer.service;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.issuer.crypto.MessageCipher;
import com.cartati.issuer.domain.Cardholder;
import com.cartati.issuer.domain.Notification;
import com.cartati.issuer.dto.NotificationResponse;
import com.cartati.issuer.dto.PageResponse;
import com.cartati.issuer.repository.CardholderRepository;
import com.cartati.issuer.repository.NotificationRepository;
import com.cartati.issuer.security.CurrentCaller;

/** Boîte SMS simulée : le porteur connecté ne lit que ses propres messages, déchiffrés pour lui seul. */
@Service
@Transactional(readOnly = true)
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final CardholderRepository cardholderRepository;
    private final MessageCipher messageCipher;
    private final CurrentCaller caller;

    public NotificationService(NotificationRepository notificationRepository,
                               CardholderRepository cardholderRepository, MessageCipher messageCipher,
                               CurrentCaller caller) {
        this.notificationRepository = notificationRepository;
        this.cardholderRepository = cardholderRepository;
        this.messageCipher = messageCipher;
        this.caller = caller;
    }

    /** Du plus récent au plus ancien ; un utilisateur sans relation bancaire a une boîte vide. */
    public PageResponse<NotificationResponse> mine(Pageable pageable) {
        UUID userId = caller.userIdOrNull();
        Page<Notification> notifications = (userId == null ? Optional.<Cardholder>empty()
                : cardholderRepository.findByUserId(userId))
                .map(c -> notificationRepository.findByCardholderId(c.getId(), pageable))
                .orElseGet(() -> Page.empty(pageable));
        return PageResponse.of(notifications, this::toResponse);
    }

    private NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(notification.getId(), notification.getType(), notification.getTransactionId(),
                messageCipher.decrypt(notification.getEncryptedMessage()), notification.getSentAt());
    }
}

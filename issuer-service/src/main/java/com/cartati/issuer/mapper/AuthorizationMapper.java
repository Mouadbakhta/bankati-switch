package com.cartati.issuer.mapper;

import org.springframework.stereotype.Component;

import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.Notification;
import com.cartati.issuer.domain.OtpChallenge;
import com.cartati.issuer.dto.IssuerAuthorizationResponse;
import com.cartati.issuer.dto.NotificationResponse;
import com.cartati.issuer.dto.OtpChallengeResponse;

/** La réponse est entièrement reconstruite depuis l'autorisation stockée : un rejeu renvoie la même décision. */
@Component
public class AuthorizationMapper {

    /** {@code challenge} : défi OTP en cours (autorisation EN_ATTENTE OTP_REQUIRED), sinon null. */
    public IssuerAuthorizationResponse toResponse(Authorization authorization, OtpChallenge challenge) {
        boolean pendingOtp = authorization.isAwaitingOtp() && challenge != null;
        return new IssuerAuthorizationResponse(authorization.getTransactionId(), authorization.getStatus(),
                authorization.getRefusalCode(), authorization.getPendingReason(),
                authorization.getAuthorizationCode(), authorization.getAmount().toCents(),
                authorization.getMaskedPan(), pendingOtp ? challenge.getExpiresAt() : null,
                pendingOtp ? challenge.getAttemptsLeft() : null, authorization.getRespondedAt());
    }

    public OtpChallengeResponse toChallengeResponse(OtpChallenge challenge) {
        return new OtpChallengeResponse(challenge.getTransactionId(), challenge.getExpiresAt(),
                challenge.getAttemptsLeft());
    }

    public NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(notification.getId(), notification.getType(),
                notification.getTransactionId(), notification.getMessage(), notification.getSentAt());
    }
}

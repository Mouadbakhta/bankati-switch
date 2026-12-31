package com.cartati.issuer.mapper;

import org.springframework.stereotype.Component;

import com.cartati.issuer.config.IssuerProperties;
import com.cartati.issuer.domain.Authorization;
import com.cartati.issuer.domain.OtpChallenge;
import com.cartati.issuer.dto.AuthorizationStateResponse;
import com.cartati.issuer.dto.IssuerAuthorizationResponse;

@Component
public class AuthorizationMapper {

    private final String issuerId;

    public AuthorizationMapper(IssuerProperties properties) {
        this.issuerId = properties.issuerId();
    }

    /** {@code challenge} : défi OTP en cours (autorisation EN_ATTENTE OTP_REQUIRED), sinon null. */
    public IssuerAuthorizationResponse toResponse(Authorization authorization, OtpChallenge challenge) {
        boolean pendingOtp = authorization.isAwaitingOtp() && challenge != null;
        return new IssuerAuthorizationResponse(authorization.getTransactionId(), authorization.getStatus(),
                authorization.getRefusalCode(), authorization.getDeclineDetail(), authorization.getPendingReason(),
                pendingOtp ? challenge.getAttemptsLeft() : null, authorization.getMaskedPan(), issuerId,
                authorization.getRespondedAt());
    }

    public AuthorizationStateResponse toState(Authorization authorization, OtpChallenge challenge) {
        return new AuthorizationStateResponse(toResponse(authorization, challenge),
                authorization.getCapturedAmount().toCents(), authorization.getRefundedAmount().toCents());
    }
}

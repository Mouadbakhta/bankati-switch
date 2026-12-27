package com.cardflow.switchservice.dto;

import java.time.Instant;
import java.util.UUID;

public record AuthorizationResponse(UUID transactionId, String status, String declineCode, String declineDetail , String pendingReason , Integer otpAttemptsRemaining, String maskedPan, String issuerId, Instant decideAt) {
}

package com.cartati.issuer.idempotency;

/** Opérations du switch dont la réponse est stockée ({@code idempotency_records.operation}). */
public enum IdempotentOperation {
    AUTHORIZATION, OTP, CAPTURE, CANCEL, REFUND
}

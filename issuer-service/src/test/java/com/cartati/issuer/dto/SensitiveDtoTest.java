package com.cartati.issuer.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.cartati.issuer.domain.Channel;

/** Un DTO journalisé par erreur (log, message d'exception) ne divulgue ni PAN, ni CVV, ni OTP. */
class SensitiveDtoTest {

    @Test
    void card_data_to_string_hides_the_pan_and_the_cvv() {
        CardData card = new CardData("4532101234567897", 12, 2029, "987");
        IssuerAuthorizationRequest request = new IssuerAuthorizationRequest(UUID.randomUUID(), 1250L, "MAD",
                Channel.POS, "M-1", null, null, card, false, Instant.now());

        assertThat(request.toString()).doesNotContain("4532101234567897").doesNotContain("987")
                .contains("pan=***");
    }

    @Test
    void otp_verify_request_to_string_hides_the_code() {
        OtpVerifyRequest request = new OtpVerifyRequest(UUID.randomUUID(), "424242");
        assertThat(request.toString()).doesNotContain("424242");
    }

    @Test
    void notification_to_string_hides_the_message() {
        NotificationResponse notification = new NotificationResponse(UUID.randomUUID(), null, null,
                "votre code de paiement est 424242", Instant.now());
        assertThat(notification.toString()).doesNotContain("424242");
    }
}

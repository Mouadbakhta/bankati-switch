package com.cartati.issuer.crypto;

import java.time.Duration;
import java.util.Base64;

import com.cartati.issuer.config.IssuerProperties;

final class CryptoTestSupport {

    static final String AES_KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
    static final String HMAC_KEY = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes());

    private CryptoTestSupport() {
    }

    static IssuerProperties properties(String aesKey, String hmacKey) {
        return new IssuerProperties(new IssuerProperties.Bins("453210", "453211", "453212"), 3, new IssuerProperties.Limits(500000, 2000000, 2000000, 5000000),
                new IssuerProperties.Crypto(aesKey, hmacKey), new IssuerProperties.Otp(Duration.ofMinutes(5), 3),
                new IssuerProperties.Prepaid(200000, 1000000, 5000000),
                new IssuerProperties.VirtualCard(Duration.ofHours(4), Duration.ofHours(24), 500000), "BANK_C");
    }

    static IssuerProperties properties() {
        return properties(AES_KEY, HMAC_KEY);
    }
}

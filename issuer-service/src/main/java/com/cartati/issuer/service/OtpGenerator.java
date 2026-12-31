package com.cartati.issuer.service;

import java.security.SecureRandom;

import org.springframework.stereotype.Component;

/** OTP à 6 chiffres (000000 à 999999) tiré par SecureRandom. Bean à part pour que les tests puissent le fixer. */
@Component
public class OtpGenerator {

    private final SecureRandom random = new SecureRandom();

    public String next() {
        return String.format("%06d", random.nextInt(1_000_000));
    }
}

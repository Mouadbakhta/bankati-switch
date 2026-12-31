package com.cartati.issuer.service;

import java.security.SecureRandom;

import org.springframework.stereotype.Component;

/** Code d'autorisation à 6 caractères [A-Z0-9] (contrat : authorizationCode), tiré par SecureRandom. */
@Component
public class AuthorizationCodeGenerator {

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final int LENGTH = 6;

    private final SecureRandom random = new SecureRandom();

    public String next() {
        StringBuilder code = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}

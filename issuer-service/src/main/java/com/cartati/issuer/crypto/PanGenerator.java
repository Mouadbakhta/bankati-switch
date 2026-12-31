package com.cartati.issuer.crypto;

import java.security.SecureRandom;

import org.springframework.stereotype.Component;

import com.cartati.issuer.common.card.Luhn;

/**
 * Génère PAN et CVV avec un générateur cryptographique (un PAN prévisible permettrait de deviner les cartes
 * des autres porteurs). PAN de 16 chiffres = BIN (6) + numéro de compte carte (9, aléatoire) + clé de Luhn (1).
 */
@Component
public class PanGenerator {

    public static final int PAN_LENGTH = 16;

    private final SecureRandom random = new SecureRandom();

    public String newPan(String bin) {
        StringBuilder pan = new StringBuilder(PAN_LENGTH).append(bin);
        while (pan.length() < PAN_LENGTH - 1) {
            pan.append(random.nextInt(10));
        }
        return pan.append(Luhn.checkDigit(pan.toString())).toString();
    }

    public String newCvv() {
        return String.format("%03d", random.nextInt(1000));
    }
}

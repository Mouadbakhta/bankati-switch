package com.cartati.issuer.common.card;

/** Clé de contrôle de Luhn (ISO/IEC 7812) des numéros de carte. */
public final class Luhn {

    private Luhn() {
    }

    /** Chiffre à ajouter à la fin de {@code partialNumber} pour que le numéro complet soit valide. */
    public static int checkDigit(String partialNumber) {
        requireDigits(partialNumber);
        return (10 - sum(partialNumber, true) % 10) % 10;
    }

    public static boolean isValid(String number) {
        return isDigits(number) && number.length() > 1 && sum(number, false) % 10 == 0;
    }

    /** Somme de Luhn, de droite à gauche : un chiffre sur deux est doublé. */
    private static int sum(String digits, boolean doubleLast) {
        int sum = 0;
        boolean doubled = doubleLast;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int digit = digits.charAt(i) - '0';
            if (doubled) {
                digit = digit > 4 ? digit * 2 - 9 : digit * 2;
            }
            sum += digit;
            doubled = !doubled;
        }
        return sum;
    }

    private static void requireDigits(String value) {
        if (!isDigits(value)) {
            // Jamais la valeur dans le message : ce peut être un PAN
            throw new IllegalArgumentException("Le numéro ne doit contenir que des chiffres");
        }
    }

    private static boolean isDigits(String value) {
        return value != null && !value.isEmpty() && value.chars().allMatch(c -> c >= '0' && c <= '9');
    }
}

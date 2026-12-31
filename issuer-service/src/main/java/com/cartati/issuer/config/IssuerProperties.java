package com.cartati.issuer.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import com.cartati.issuer.domain.KycLevel;

/**
 * Paramètres de la banque émettrice (préfixe {@code cartati.issuer}).
 *
 * @param bin           BIN de la banque (6 chiffres) : préfixe de tous les PAN émis, clé de routage du switch
 * @param cardValidityYears durée de validité d'une carte
 * @param limits        plafonds par défaut et maximaux, en centimes
 * @param crypto        clés de protection du PAN (variables d'environnement uniquement)
 * @param otp           3D Secure simplifié : durée de vie du code et nombre d'essais
 * @param prepaid       carte prépayée : plafond de solde par niveau KYC, en centimes
 * @param virtualCard   carte virtuelle : durée de validité par défaut et maximale, montant maximum
 * @param issuerId      identifiant de la banque dans le switch (bin_ranges.issuer_id) : seuls les reversals
 *                      adressés à cet émetteur sont traités, et ses accusés le portent
 */
@ConfigurationProperties("cartati.issuer")
public record IssuerProperties(
        @DefaultValue("453210") String bin,
        @DefaultValue("3") int cardValidityYears,
        @DefaultValue Limits limits,
        @DefaultValue Crypto crypto,
        @DefaultValue Otp otp,
        @DefaultValue Prepaid prepaid,
        @DefaultValue VirtualCard virtualCard,
        @DefaultValue("BANK_C") String issuerId
) {

    public IssuerProperties {
        if (bin == null || !bin.matches("\\d{6}")) {
            throw new IllegalArgumentException("cartati.issuer.bin doit contenir 6 chiffres");
        }
    }

    /** Défauts : 5 000 MAD/jour, 20 000 MAD/mois ; maximum : 20 000 MAD/jour, 50 000 MAD/mois. */
    public record Limits(
            @DefaultValue("500000") long defaultDaily,
            @DefaultValue("2000000") long defaultMonthly,
            @DefaultValue("2000000") long maxDaily,
            @DefaultValue("5000000") long maxMonthly
    ) {
    }

    /**
     * @param panEncryptionKey clé AES-256 en base64 (32 octets) : {@code PAN_ENCRYPTION_KEY}
     * @param panHmacKey       clé HMAC-SHA256 en base64 (32 octets au moins) : {@code PAN_HMAC_KEY}
     */
    public record Crypto(
            @DefaultValue("") String panEncryptionKey,
            @DefaultValue("") String panHmacKey
    ) {
    }

    /**
     * Plafond de solde (disponible + provisions) d'une prépayée selon son niveau KYC. Défauts : 2 000 MAD sans
     * pièce d'identité, 10 000 MAD vérifiée, 50 000 MAD dossier complet.
     */
    public record Prepaid(
            @DefaultValue("200000") long basicCeiling,
            @DefaultValue("1000000") long verifiedCeiling,
            @DefaultValue("5000000") long fullCeiling
    ) {

        public long ceiling(KycLevel level) {
            return switch (level) {
                case BASIC -> basicCeiling;
                case VERIFIED -> verifiedCeiling;
                case FULL -> fullCeiling;
            };
        }
    }

    /**
     * Carte virtuelle temporaire : valable {@code defaultValidity} (4 h) si rien n'est demandé, au plus
     * {@code maxValidity} (24 h) ; montant maximum cumulé au plus {@code maxAmount} (5 000 MAD).
     */
    public record VirtualCard(
            @DefaultValue("PT4H") Duration defaultValidity,
            @DefaultValue("PT24H") Duration maxValidity,
            @DefaultValue("500000") long maxAmount
    ) {
    }

    /** Défauts du contrat : OTP valable 5 minutes, 3 essais au total par transaction. */
    public record Otp(
            @DefaultValue("PT5M") Duration ttl,
            @DefaultValue("3") int maxAttempts
    ) {
    }
}

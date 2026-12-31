package com.cartati.issuer.common.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Identités de service à service (contrat ABC, D8) : {@code X-Client-Id} et {@code X-Client-Secret}. Sans les deux
 * secrets le service refuse de démarrer, plutôt que d'accepter n'importe qui ou d'être refusé partout.
 */
@Component
public class ServiceCredentials {

    public static final String CLIENT_ID_HEADER = "X-Client-Id";
    public static final String CLIENT_SECRET_HEADER = "X-Client-Secret";
    public static final String SWITCH_CLIENT_ID = "SWITCH-SERVICE";
    static final String ISSUER_CLIENT_ID = "ISSUER-SERVICE";

    private final byte[] switchSecret;
    private final String issuerSecret;

    public ServiceCredentials(CartatiSecurityProperties properties) {
        this.switchSecret = required(properties.switchClientSecret(), "SWITCH_SERVICE_CLIENT_SECRET",
                "secret présenté par le switch").getBytes(StandardCharsets.UTF_8);
        this.issuerSecret = required(properties.issuerClientSecret(), "ISSUER_SERVICE_CLIENT_SECRET",
                "secret de l'émetteur pour ses appels sortants");
    }

    /** Secret comparé en temps constant : la durée de la réponse n'apprend rien sur lui. */
    boolean isSwitch(String clientId, String clientSecret) {
        if (clientId == null || clientSecret == null) {
            return false;
        }
        boolean secretMatches = MessageDigest.isEqual(switchSecret, clientSecret.getBytes(StandardCharsets.UTF_8));
        return SWITCH_CLIENT_ID.equals(clientId) && secretMatches;
    }

    String issuerSecret() {
        return issuerSecret;
    }

    private static String required(String secret, String variable, String purpose) {
        if (!StringUtils.hasText(secret)) {
            throw new IllegalStateException(variable + " manquant (" + purpose + ") : le service ne peut pas démarrer");
        }
        return secret;
    }
}

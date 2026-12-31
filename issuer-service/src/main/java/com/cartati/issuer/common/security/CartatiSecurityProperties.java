package com.cartati.issuer.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Sécurité du service (préfixe {@code cartati.security}).
 *
 * @param switchClientSecret secret présenté par le switch ({@code SWITCH_SERVICE_CLIENT_SECRET})
 * @param issuerClientSecret secret présenté par l'émetteur à ses appels sortants ({@code ISSUER_SERVICE_CLIENT_SECRET})
 */
@ConfigurationProperties("cartati.security")
public record CartatiSecurityProperties(@DefaultValue Jwt jwt, @DefaultValue("") String switchClientSecret,
                                        @DefaultValue("") String issuerClientSecret) {

    /**
     * Vérification de la signature des JWT (RS256) : l'une des deux valeurs est obligatoire.
     *
     * @param jwkSetUri JWKS de user-service ({@code CARTATI_SECURITY_JWT_JWKSETURI})
     * @param publicKey clé publique RSA fixe, PEM ou base64 ({@code CARTATI_SECURITY_JWT_PUBLICKEY}) ; prioritaire
     */
    public record Jwt(String jwkSetUri, String publicKey) {
    }

    @Override
    public String toString() {
        return "CartatiSecurityProperties[jwt=" + jwt + ", secrets=***]";
    }
}

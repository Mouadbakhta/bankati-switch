package com.cartati.issuer.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Sécurité du service (préfixe {@code cartati.security}). */
@ConfigurationProperties("cartati.security")
public record CartatiSecurityProperties(@DefaultValue Jwt jwt, @DefaultValue ServiceToken serviceToken) {

    /**
     * Vérification de la signature des JWT (RS256) : l'une des deux valeurs est obligatoire.
     *
     * @param jwkSetUri JWKS de user-service ({@code CARTATI_SECURITY_JWT_JWKSETURI})
     * @param publicKey clé publique RSA fixe, PEM ou base64 ({@code CARTATI_SECURITY_JWT_PUBLICKEY}) ; prioritaire
     */
    public record Jwt(String jwkSetUri, String publicKey) {
    }

    /** Jeton de service des appels sortants (OAuth2 client credentials) ; sans {@code tokenUri}, aucun jeton. */
    public record ServiceToken(String tokenUri, String clientId, String clientSecret) {

        @Override
        public String toString() {
            return "ServiceToken[tokenUri=" + tokenUri + ", clientId=" + clientId + ", clientSecret=***]";
        }
    }
}

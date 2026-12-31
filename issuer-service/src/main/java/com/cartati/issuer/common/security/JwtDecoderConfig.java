package com.cartati.issuer.common.security;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;

import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.util.StringUtils;

/** Clé de vérification des JWT : sans elle le service refuse de démarrer, plutôt que d'accepter ou tout refuser. */
@Configuration
public class JwtDecoderConfig {

    private static final Duration JWKS_TIMEOUT = Duration.ofSeconds(3);

    @Bean
    public JwtDecoder jwtDecoder(CartatiSecurityProperties properties, RestTemplateBuilder http) {
        CartatiSecurityProperties.Jwt jwt = properties.jwt();
        if (StringUtils.hasText(jwt.publicKey())) {
            return NimbusJwtDecoder.withPublicKey(rsaPublicKey(jwt.publicKey())).build();
        }
        if (StringUtils.hasText(jwt.jwkSetUri())) {
            return NimbusJwtDecoder.withJwkSetUri(jwt.jwkSetUri())
                    .restOperations(http.setConnectTimeout(JWKS_TIMEOUT).setReadTimeout(JWKS_TIMEOUT).build())
                    .build();
        }
        throw new IllegalStateException("Vérification des JWT non configurée : renseigner CARTATI_SECURITY_JWT_JWKSETURI "
                + "(JWKS de user-service) ou CARTATI_SECURITY_JWT_PUBLICKEY (clé publique RSA)");
    }

    static RSAPublicKey rsaPublicKey(String pemOrBase64) {
        String base64 = pemOrBase64.replaceAll("-----(BEGIN|END) PUBLIC KEY-----", "").replaceAll("\\s", "");
        try {
            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            throw new IllegalStateException("CARTATI_SECURITY_JWT_PUBLICKEY n'est pas une clé publique RSA valide", e);
        }
    }
}

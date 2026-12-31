package com.cartati.issuer.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** Appelants de test : JWT d'un utilisateur (spring-security-test), ou en-têtes de service du switch. */
public final class TestJwt {

    private TestJwt() {
    }

    public static RequestPostProcessor user(UUID userId, String... roles) {
        return jwt().jwt(j -> j.subject(userId.toString()))
                .authorities(Arrays.stream(roles).map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    public static RequestPostProcessor agent() {
        return user(UUID.randomUUID(), "AGENT");
    }

    public static RequestPostProcessor client(UUID userId) {
        return user(userId, "CLIENT");
    }

    /** Le switch : X-Client-Id et son secret de test (application-test.yml). */
    public static RequestPostProcessor switchClient() {
        return switchClient(testSecret("cartati.security.switch-client-secret"));
    }

    public static RequestPostProcessor switchClient(String secret) {
        return request -> {
            request.addHeader("X-Client-Id", "SWITCH-SERVICE");
            request.addHeader("X-Client-Secret", secret);
            return request;
        };
    }

    /** Les secrets de test ne sont écrits que dans application-test.yml. */
    public static String testSecret(String property) {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-test.yml"));
        return Objects.requireNonNull(yaml.getObject()).getProperty(property);
    }

    /** JWT de service, avec le rôle SERVICE : il ne donne accès à rien. */
    public static RequestPostProcessor service() {
        return jwt().jwt(j -> j.subject("switch-service"))
                .authorities(new SimpleGrantedAuthority("ROLE_SERVICE"));
    }
}

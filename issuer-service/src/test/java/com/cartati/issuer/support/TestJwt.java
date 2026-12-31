package com.cartati.issuer.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.Arrays;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** JWT de test (spring-security-test) : sujet + rôles, comme un jeton de user-service. */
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

    /** Jeton de service du switch (client credentials) : sujet non UUID, rôle SERVICE. */
    public static RequestPostProcessor service() {
        return jwt().jwt(j -> j.subject("switch-service"))
                .authorities(new SimpleGrantedAuthority("ROLE_SERVICE"));
    }
}

package com.cartati.issuer.common.security;

import java.io.IOException;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Authentifie le switch par {@code X-Client-Id} et {@code X-Client-Secret}. En-têtes absents : la requête continue
 * (un JWT peut l'authentifier) ; présents mais faux : 401.
 */
class ClientCredentialsFilter extends OncePerRequestFilter {

    /** Sans le préfixe ROLE_ : un claim {@code roles} de JWT ne peut pas la donner. */
    static final String SWITCH_AUTHORITY = "CLIENT_" + ServiceCredentials.SWITCH_CLIENT_ID;

    private final ServiceCredentials credentials;
    private final AuthenticationEntryPoint entryPoint;

    ClientCredentialsFilter(ServiceCredentials credentials, AuthenticationEntryPoint entryPoint) {
        this.credentials = credentials;
        this.entryPoint = entryPoint;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String clientId = request.getHeader(ServiceCredentials.CLIENT_ID_HEADER);
        String clientSecret = request.getHeader(ServiceCredentials.CLIENT_SECRET_HEADER);
        if (clientId == null && clientSecret == null) {
            chain.doFilter(request, response);
            return;
        }
        if (!credentials.isSwitch(clientId, clientSecret)) {
            SecurityContextHolder.clearContext();
            entryPoint.commence(request, response, new BadCredentialsException("Identifiants de service invalides"));
            return;
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new PreAuthenticatedAuthenticationToken(clientId, null,
                AuthorityUtils.createAuthorityList(SWITCH_AUTHORITY)));
        SecurityContextHolder.setContext(context);
        chain.doFilter(request, response);
    }
}

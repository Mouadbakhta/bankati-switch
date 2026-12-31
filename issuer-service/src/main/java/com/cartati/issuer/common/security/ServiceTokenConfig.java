package com.cartati.issuer.common.security;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.ClientCredentialsOAuth2AuthorizedClientProvider;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.endpoint.DefaultClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;

/** Jeton de service : actif seulement si {@code cartati.security.service-token.token-uri} est renseigné. */
@Configuration
@ConditionalOnProperty("cartati.security.service-token.token-uri")
public class ServiceTokenConfig {

    private static final String REGISTRATION_ID = "cartati-service";
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    @Bean
    public ServiceTokenInterceptor serviceTokenInterceptor(CartatiSecurityProperties properties,
                                                           RestTemplateBuilder http,
                                                           @Value("${spring.application.name}") String serviceName) {
        CartatiSecurityProperties.ServiceToken settings = properties.serviceToken();
        var registrations = new InMemoryClientRegistrationRepository(
                ClientRegistration.withRegistrationId(REGISTRATION_ID)
                        .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                        .tokenUri(settings.tokenUri())
                        .clientId(settings.clientId())
                        .clientSecret(settings.clientSecret())
                        .build());

        var tokenClient = new DefaultClientCredentialsTokenResponseClient();
        tokenClient.setRestOperations(http.setConnectTimeout(TIMEOUT).setReadTimeout(TIMEOUT)
                .messageConverters(new FormHttpMessageConverter(), new OAuth2AccessTokenResponseHttpMessageConverter())
                .errorHandler(new OAuth2ErrorResponseErrorHandler())
                .build());
        var provider = new ClientCredentialsOAuth2AuthorizedClientProvider();
        provider.setAccessTokenResponseClient(tokenClient);

        var clients = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations,
                new InMemoryOAuth2AuthorizedClientService(registrations));
        clients.setAuthorizedClientProvider(provider);
        return new ServiceTokenInterceptor(clients, REGISTRATION_ID, serviceName);
    }
}

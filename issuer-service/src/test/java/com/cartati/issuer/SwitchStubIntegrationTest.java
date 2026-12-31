package com.cartati.issuer;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;

/**
 * Tests de la réconciliation avec un switch simulé (WireMock) qui sert les fichiers de compensation. Le stub est
 * vidé avant chaque test.
 */
public abstract class SwitchStubIntegrationTest extends PostgresIntegrationTest {

    protected static final WireMockServer SWITCH = new WireMockServer(WireMockConfiguration.options().dynamicPort());

    static {
        SWITCH.start();
    }

    @DynamicPropertySource
    static void switchUrl(DynamicPropertyRegistry registry) {
        registry.add("cartati.issuer.reconciliation.switch-base-url", SWITCH::baseUrl);
    }

    @BeforeEach
    void resetSwitch() {
        SWITCH.resetAll();
    }
}

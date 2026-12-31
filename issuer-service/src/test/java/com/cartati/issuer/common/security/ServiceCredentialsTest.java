package com.cartati.issuer.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ServiceCredentialsTest {

    private static ServiceCredentials credentials(String switchSecret, String issuerSecret) {
        return new ServiceCredentials(new CartatiSecurityProperties(null, switchSecret, issuerSecret));
    }

    @Test
    void the_service_does_not_start_without_both_secrets() {
        assertThatThrownBy(() -> credentials("", "issuer")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SWITCH_SERVICE_CLIENT_SECRET");
        assertThatThrownBy(() -> credentials("switch", " ")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ISSUER_SERVICE_CLIENT_SECRET");
    }

    @Test
    void only_the_switch_with_its_secret_is_recognized() {
        ServiceCredentials credentials = credentials("switch", "issuer");

        assertThat(credentials.isSwitch("SWITCH-SERVICE", "switch")).isTrue();
        assertThat(credentials.isSwitch("SWITCH-SERVICE", "issuer")).isFalse();
        assertThat(credentials.isSwitch("ISSUER-SERVICE", "issuer")).isFalse();
        assertThat(credentials.isSwitch("TOKEN-SERVICE", "switch")).isFalse();
        assertThat(credentials.isSwitch(null, "switch")).isFalse();
        assertThat(credentials.isSwitch("SWITCH-SERVICE", null)).isFalse();
    }

    @Test
    void the_secrets_never_appear_in_to_string() {
        assertThat(new CartatiSecurityProperties(null, "switch-value", "issuer-value").toString())
                .doesNotContain("switch-value").doesNotContain("issuer-value");
    }
}

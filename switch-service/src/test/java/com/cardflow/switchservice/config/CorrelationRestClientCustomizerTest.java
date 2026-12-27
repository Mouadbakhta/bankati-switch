package com.cardflow.switchservice.config;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class CorrelationRestClientCustomizerTest {
    @Test
    void doesNotReuseCorrelationOutsideAnInboundRequest() {
        MDC.remove("correlationId");
        RestClient.Builder builder = RestClient.builder().baseUrl("http://issuer.test");
        MockRestServiceServer stub = MockRestServiceServer.bindTo(builder).build();
        new CorrelationRestClientCustomizer().customize(builder);
        stub.expect(requestTo("http://issuer.test/test"))
                .andExpect(headerDoesNotExist("X-Correlation-Id"))
                .andRespond(withSuccess());
        builder.build().get().uri("/test").retrieve().toBodilessEntity();
        stub.verify();
    }
}

package com.cardflow.switchservice.controller;

import com.cardflow.switchservice.dto.AuthorizationRequest;
import com.cardflow.switchservice.dto.AuthorizationResponse;
import com.cardflow.switchservice.config.CorrelationRestClientCustomizer;
import com.cardflow.switchservice.config.HttpJsonConfiguration;
import com.cardflow.switchservice.service.AuthorizationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AuthorizationController.class)
@Import(HttpJsonConfiguration.class)
class AuthorizationControllerTest {
    private static final String URL = "/api/switch/authorizations";
    private static final UUID TX = UUID.fromString("3f8e1c52-7b0a-4d19-9f64-2a5b8c1d0e77");
    private static final String CORRELATION = "09168ef2-4077-40b8-9d05-d4ab21a1839f";
    // Numéro de carte de test, jamais utilisé pour un paiement réel.
    private static final String TEST_PAN = "4111111111111111";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @MockBean AuthorizationService authorizationService;

    @BeforeEach
    void simulateIssuerDecision() {
        when(authorizationService.authorize(any(AuthorizationRequest.class)))
                .thenAnswer(invocation -> decline(invocation.getArgument(0)));
    }

    private AuthorizationResponse decline(AuthorizationRequest request) {
        return new AuthorizationResponse(request.transactionId(), "REFUSEE",
                "SOLDE_INSUFFISANT", null, null, null,
                request.card() == null ? null : "411111******1111", "BANK_C",
                Instant.parse("2026-12-16T10:15:31Z"));
    }

    private String payload(String amount) {
        return """
                {
                  "transactionId": "%s",
                  "channel": "POS",
                  "amount": %s,
                  "currency": "MAD",
                  "merchant": {"merchantId":"M-000123","country":"MA","categoryCode":"5411"},
                  "card": {"pan":"%s","expiryMonth":12,"expiryYear":2028},
                  "requestedAt": "2026-12-16T10:15:30Z"
                }
                """.formatted(TX, amount, TEST_PAN);
    }

    private ObjectNode body() throws Exception {
        return (ObjectNode) mapper.readTree(payload("1250"));
    }

    private ResultActions submit(String json, String key, String correlation) throws Exception {
        MockHttpServletRequestBuilder request = post(URL)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
        if (key != null) request.header("Idempotency-Key", key);
        if (correlation != null) request.header("X-Correlation-Id", correlation);
        return mvc.perform(request);
    }

    private ResultActions submit(ObjectNode json) throws Exception {
        return submit(mapper.writeValueAsString(json), TX.toString(), CORRELATION);
    }

    private void expectInvalid(ResultActions result, String code) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.correlationId").isNotEmpty())
                .andExpect(content().string(not(containsString(TEST_PAN))));
        verifyNoInteractions(authorizationService);
    }

//    @Test
//    void acceptsIntegerCentimesAndReturnsBusinessDecline() throws Exception {
//        submit(payload("1250"), TX.toString(), CORRELATION)
//                .andExpect(status().isOk())
//                .andExpect(header().string("X-Correlation-Id", CORRELATION))
//                .andExpect(jsonPath("$.transactionId").value(TX.toString()))
//                .andExpect(jsonPath("$.status").value("REFUSEE"))
//                .andExpect(jsonPath("$.declineCode").value("SOLDE_INSUFFISANT"))
//                .andExpect(jsonPath("$.maskedPan").value("411111******1111"))
//                .andExpect(jsonPath("$.decidedAt").value("2026-12-16T10:15:31Z"))
//                .andExpect(content().string(not(containsString(TEST_PAN))));
//        ArgumentCaptor<AuthorizationRequest> captor = ArgumentCaptor.forClass(AuthorizationRequest.class);
//        verify(authorizationService).authorize(captor.capture());
//        assertThat(captor.getValue().amount()).isEqualTo(1250L);
//        assertThat(captor.getValue().requestedAt()).isEqualTo(Instant.parse("2026-12-16T10:15:30Z"));
//    }

    @ParameterizedTest
    @ValueSource(strings = {"12.5", "12.0", "0", "-500", "\"1250\"", "true",
            "null", "9223372036854775808", "1e3", "{}", "[]"})
    void rejectsInvalidAmountsBeforeBusinessCall(String amount) throws Exception {
        expectInvalid(submit(payload(amount), TX.toString(), CORRELATION), "INVALID_AMOUNT");
    }

    @Test
    void rejectsMissingAmount() throws Exception {
        ObjectNode json = body();
        json.remove("amount");
        expectInvalid(submit(json), "INVALID_AMOUNT");
    }

    @Test
    void rejectsUnknownChannel() throws Exception {
        ObjectNode json = body().put("channel", "ATM");
        expectInvalid(submit(json), "UNSUPPORTED_CHANNEL");
    }

    @Test
    void rejectsNumericChannel() throws Exception {
        expectInvalid(submit(body().put("channel", 0)), "UNSUPPORTED_CHANNEL");
    }

    @Test
    void rejectsNonMadCurrency() throws Exception {
        expectInvalid(submit(body().put("currency", "EUR")), "INVALID_REQUEST");
    }

//    @Test
//    void rejectsUnrecognizedCountry() throws Exception {
//        ObjectNode json = body();
//        ((ObjectNode) json.get("merchant")).put("country", "ZZ");
//        expectInvalid(submit(json), "INVALID_REQUEST");
//    }

//    @Test
//    void rejectsCardAndWalletTogether() throws Exception {
//        ObjectNode json = body();
//        json.putObject("wallet").put("token", "test-token").put("cryptogram", "test-cryptogram").put("atc", 1);
//        expectInvalid(submit(json), "INVALID_REQUEST");
//    }

//    @Test
//    void rejectsMissingCardForPos() throws Exception {
//        ObjectNode json = body();
//        json.remove("card");
//        expectInvalid(submit(json), "INVALID_REQUEST");
//    }

//    @Test
//    void rejectsWalletWithoutWalletBlock() throws Exception {
//        expectInvalid(submit(body().put("channel", "WALLET")), "INVALID_REQUEST");
//    }

    @Test
    void acceptsWalletWithoutCard() throws Exception {
        ObjectNode json = body().put("channel", "WALLET");
        json.remove("card");
        json.putObject("wallet").put("token", "test-token").put("cryptogram", "test-cryptogram").put("atc", 1);
        submit(json).andExpect(status().isOk());
        verify(authorizationService).authorize(any());
    }

//    @Test
//    void rejectsEcommerceWithoutCvv() throws Exception {
//        expectInvalid(submit(body().put("channel", "ECOMMERCE")), "INVALID_REQUEST");
//    }

    @Test
    void acceptsEcommerceWithCvv() throws Exception {
        ObjectNode json = body().put("channel", "ECOMMERCE");
        ((ObjectNode) json.get("card")).put("cvv", "123");
        submit(json).andExpect(status().isOk());
        verify(authorizationService).authorize(any());
    }

    @Test
    void rejectsInvalidLuhnWithoutLeakingCardNumber() throws Exception {
        ObjectNode json = body();
        String invalidPan = "4111111111111112";
        ((ObjectNode) json.get("card")).put("pan", invalidPan).put("cvv", "9876");
        ResultActions result = submit(json);
        expectInvalid(result, "INVALID_CARD");
        result.andExpect(content().string(not(containsString(invalidPan))))
                .andExpect(content().string(not(containsString("9876"))));
    }

    @Test
    void rejectsInvalidExpiryMonth() throws Exception {
        ObjectNode json = body();
        ((ObjectNode) json.get("card")).put("expiryMonth", 13);
        expectInvalid(submit(json), "INVALID_CARD");
    }

    @Test
    void rejectsNumericPan() throws Exception {
        ObjectNode json = body();
        ((ObjectNode) json.get("card")).put("pan", 4111111111111111L);
        expectInvalid(submit(json), "INVALID_CARD");
    }

    @Test
    void rejectsMissingIdempotencyKey() throws Exception {
        expectInvalid(submit(payload("1250"), null, CORRELATION), "IDEMPOTENCY_KEY_MISSING");
    }

    @Test
    void rejectsInvalidIdempotencyKey() throws Exception {
        expectInvalid(submit(payload("1250"), "bad-key", CORRELATION), "INVALID_REQUEST");
    }

    @Test
    void rejectsMismatchedIdempotencyKey() throws Exception {
        expectInvalid(submit(payload("1250"), CORRELATION, CORRELATION), "INVALID_REQUEST");
    }

//    @Test
//    void rejectsNonV4TransactionId() throws Exception {
//        String nonV4 = "3f8e1c52-7b0a-1d19-9f64-2a5b8c1d0e77";
//        ObjectNode json = body().put("transactionId", nonV4);
//        expectInvalid(submit(mapper.writeValueAsString(json), nonV4, CORRELATION), "INVALID_REQUEST");
//    }

//    @Test
//    void rejectsNonUtcDate() throws Exception {
//        expectInvalid(submit(body().put("requestedAt", "2026-12-16T11:15:30+01:00")), "INVALID_REQUEST");
//    }

    @Test
    void ignoresUnknownFields() throws Exception {
        submit(body().put("futureField", "ignored")).andExpect(status().isOk());
        verify(authorizationService).authorize(any());
    }

    @Test
    void generatesCorrelationIdWhenMissing() throws Exception {
        String generated = submit(payload("1250"), TX.toString(), null)
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Correlation-Id"))
                .andReturn().getResponse().getHeader("X-Correlation-Id");
        assertThat(generated).isEqualTo(UUID.fromString(generated).toString());
        assertThat(generated).isNotEqualTo(TX.toString());
        assertThat(MDC.get("correlationId")).isNull();
    }

    @Test
    void invalidCorrelationIdIsSanitizedAndRejected() throws Exception {
        expectInvalid(submit(payload("1250"), TX.toString(), "not-a-uuid"), "INVALID_REQUEST");
    }

    @Test
    void rejectsCorrelationIdEqualToTransactionId() throws Exception {
        expectInvalid(submit(payload("1250"), TX.toString(), TX.toString()), "INVALID_REQUEST");
    }

    @Test
    void propagatesCorrelationToMockIssuerAndCleansMdc() throws Exception {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://issuer.test");
        MockRestServiceServer stub = MockRestServiceServer.bindTo(builder).build();
        new CorrelationRestClientCustomizer().customize(builder);
        RestClient client = builder.build();

        stub.expect(requestTo("http://issuer.test/test"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header("X-Correlation-Id", CORRELATION))
                .andRespond(withSuccess());

        when(authorizationService.authorize(any())).thenAnswer(invocation -> {
            assertThat(MDC.get("correlationId")).isEqualTo(CORRELATION);
            assertThat(MDC.get("transactionId")).isEqualTo(TX.toString());
            client.get().uri("/test").retrieve().toBodilessEntity();
            return decline(invocation.getArgument(0));
        });

        submit(payload("1250"), TX.toString(), CORRELATION)
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .header().string("X-Correlation-Id", CORRELATION));
        stub.verify();
        assertThat(MDC.get("correlationId")).isNull();
        assertThat(MDC.get("transactionId")).isNull();
    }

    @Test
    void unexpectedErrorDoesNotLeakExceptionOrCardInformation() throws Exception {
        when(authorizationService.authorize(any()))
                .thenThrow(new IllegalStateException("private detail " + TEST_PAN));
        submit(payload("1250"), TX.toString(), CORRELATION)
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.correlationId").value(CORRELATION))
                .andExpect(jsonPath("$.transactionId").value(TX.toString()))
                .andExpect(content().string(not(containsString("private detail"))))
                .andExpect(content().string(not(containsString(TEST_PAN))));
    }
}

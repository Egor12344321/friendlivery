package com.globallogix.payment;

import com.globallogix.service.payment.PaymentProvider;
import com.globallogix.service.yookassa.YokassaClient;
import com.globallogix.service.yookassa.YooKassaPaymentApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class YokassaPaymentStatusTest {
    private static final String PAYMENT_ID = "2e18870f-000f-5000-9000-1e234f8df7be";
    private static final String PAYMENT_URL = "https://api.yookassa.ru/v3/payments/" + PAYMENT_ID;

    private MockRestServiceServer server;
    private PaymentProvider client;

    @BeforeEach
    void setUp() {
        var builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        var api = new YooKassaPaymentApi(builder, "shop", "secret", "https://api.yookassa.ru");
        client = new YokassaClient(api, "https://example.test/return");
    }

    @ParameterizedTest
    @ValueSource(strings = {"pending", "waiting_for_capture", "succeeded", "canceled"})
    void returnsTheCurrentStatusFromYooKassa(String status) {
        server.expect(requestTo(PAYMENT_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Basic c2hvcDpzZWNyZXQ="))
                .andExpect(headerDoesNotExist("Idempotence-Key"))
                .andRespond(withSuccess("""
                        {"id":"%s","status":"%s","amount":{"value":"10.00","currency":"RUB"}}
                        """.formatted(PAYMENT_ID, status), MediaType.APPLICATION_JSON));

        assertEquals(status, client.getPaymentStatus(PAYMENT_ID));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "{\"status\":\" \"}"})
    void rejectsResponsesWithoutAStatus(String body) {
        server.expect(requestTo(PAYMENT_URL)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        assertThrows(IllegalStateException.class, () -> client.getPaymentStatus(PAYMENT_ID));
        server.verify();
    }

    @Test
    void propagatesPaymentNotFound() {
        server.expect(requestTo(PAYMENT_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThrows(HttpClientErrorException.NotFound.class, () -> client.getPaymentStatus(PAYMENT_ID));
        server.verify();
    }

    @Test
    void rejectsBlankPaymentIdBeforeRequestingYooKassa() {
        assertThrows(IllegalArgumentException.class, () -> client.getPaymentStatus(" "));
    }
}

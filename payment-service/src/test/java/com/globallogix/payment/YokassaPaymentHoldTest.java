package com.globallogix.payment;

import com.globallogix.service.yookassa.YokassaClient;
import com.globallogix.service.yookassa.YooKassaPaymentApi;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class YokassaPaymentHoldTest {
    @ParameterizedTest
    @CsvSource({
            "waiting_for_capture, 600, true",
            "waiting_for_capture, -600, false",
            "waiting_for_capture, , false",
            "pending, 600, false",
            "canceled, 600, false"
    })
    void onlyAnUnexpiredAuthorizationAllowsPickup(String status, Long expiryOffsetSeconds, boolean ready) {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var api = new YooKassaPaymentApi(builder, "shop", "secret", "https://api.yookassa.ru");
        var client = new YokassaClient(api, "https://example.test/return");
        String expiry = expiryOffsetSeconds == null ? "null" : "\"" + Instant.now().plusSeconds(expiryOffsetSeconds) + "\"";

        server.expect(requestTo("https://api.yookassa.ru/v3/payments/external-42"))
                .andRespond(withSuccess("""
                        {"id":"external-42","status":"%s","amount":{"value":"10.00","currency":"RUB"},"expires_at":%s}
                        """.formatted(status, expiry), MediaType.APPLICATION_JSON));

        assertEquals(ready, client.hasActiveHold("external-42", BigDecimal.TEN));
        server.verify();
    }
}

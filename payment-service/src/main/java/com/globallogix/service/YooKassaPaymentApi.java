package com.globallogix.service;

import com.globallogix.dto.YooKassaPaymentRequest;
import com.globallogix.dto.YooKassaPaymentResponse;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
public class YooKassaPaymentApi {
    private final RestClient restClient;
    private final String shopId;
    private final String secretKey;

    public YooKassaPaymentApi(
            RestClient.Builder builder,
            @Value("${YOOKASSA_SHOP_ID:}") String shopId,
            @Value("${YOOKASSA_SECRET_KEY:}") String secretKey
    ) {
        this.restClient = builder.baseUrl("https://api.yookassa.ru").build();
        this.shopId = shopId;
        this.secretKey = secretKey;
    }

    @CircuitBreaker(name = "yookassa")
    @RateLimiter(name = "yookassa")
    public YooKassaPaymentResponse createPayment(
            String operationKey,
            YooKassaPaymentRequest request
    ) {
        requireCredentials();

        YooKassaPaymentResponse response = restClient.post()
                .uri("/v3/payments")
                .headers(headers -> headers.setBasicAuth(shopId, secretKey))
                .header("Idempotence-Key", operationKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(YooKassaPaymentResponse.class);

        if (response == null) {
            throw new IllegalStateException("YooKassa returned an empty payment response");
        }

        return response;
    }

    @CircuitBreaker(name = "yookassa")
    @RateLimiter(name = "yookassa")
    public YooKassaPaymentResponse getPayment(String paymentId) {
        if (paymentId == null || paymentId.isBlank()) {
            throw new IllegalArgumentException("YooKassa payment ID is required");
        }
        requireCredentials();

        YooKassaPaymentResponse response = restClient.get()
                .uri("/v3/payments/{paymentId}", paymentId)
                .headers(headers -> headers.setBasicAuth(shopId, secretKey))
                .retrieve()
                .body(YooKassaPaymentResponse.class);

        return requirePaymentStatus(response);
    }

    @CircuitBreaker(name = "yookassa")
    @RateLimiter(name = "yookassa-capture")
    public YooKassaPaymentResponse capturePayment(
            String operationKey, String paymentId, YooKassaPaymentRequest.Amount amount
    ) {
        requireCredentials();
        YooKassaPaymentResponse response = restClient.post()
                .uri("/v3/payments/{paymentId}/capture", paymentId)
                .headers(headers -> headers.setBasicAuth(shopId, secretKey))
                .header("Idempotence-Key", operationKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("amount", amount))
                .retrieve()
                .body(YooKassaPaymentResponse.class);

        return requirePaymentStatus(response);
    }

    private YooKassaPaymentResponse requirePaymentStatus(YooKassaPaymentResponse response) {
        if (response == null || response.status() == null || response.status().isBlank()) {
            throw new IllegalStateException("YooKassa did not return a payment status");
        }
        return response;
    }

    private void requireCredentials() {
        if (shopId.isBlank() || secretKey.isBlank()) {
            throw new IllegalArgumentException("YooKassa credentials are missing");
        }
    }
}

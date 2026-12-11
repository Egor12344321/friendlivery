package com.globallogix.service.yookassa;

import com.globallogix.dto.YooKassaPaymentRequest;
import com.globallogix.dto.YooKassaPaymentResponse;
import com.globallogix.dto.YooKassaRefundResponse;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
@Retry(name = "yookassa")
public class YooKassaPaymentApi {
    private final RestClient restClient;
    private final String shopId;
    private final String secretKey;

    public YooKassaPaymentApi(
            RestClient.Builder builder,
            @Value("${yookassa.shop-id}") String shopId,
            @Value("${yookassa.secret-key}") String secretKey,
            @Value("${yookassa.base-url}") String baseUrl
    ) {
        this.restClient = builder.baseUrl(baseUrl).build();
        this.shopId = shopId;
        this.secretKey = secretKey;
    }

    @CircuitBreaker(name = "yookassa")
    @RateLimiter(name = "yookassa-create")
    public YooKassaPaymentResponse createPayment(
            String operationKey,
            YooKassaPaymentRequest request
    ) {
        YooKassaPaymentResponse response = post("/v3/payments", operationKey)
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
        requirePaymentId(paymentId);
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
        YooKassaPaymentResponse response = post("/v3/payments/{paymentId}/capture", operationKey, paymentId)
                .body(Map.of("amount", amount))
                .retrieve()
                .body(YooKassaPaymentResponse.class);

        return requirePaymentStatus(response);
    }

    @CircuitBreaker(name = "yookassa")
    @RateLimiter(name = "yookassa-cancel-refund")
    public YooKassaPaymentResponse cancelPayment(String operationKey, String paymentId) {
        requirePaymentId(paymentId);
        YooKassaPaymentResponse response = post("/v3/payments/{paymentId}/cancel", operationKey, paymentId)
                .body(Map.of())
                .retrieve()
                .body(YooKassaPaymentResponse.class);
        return requirePaymentStatus(response);
    }

    @CircuitBreaker(name = "yookassa")
    @RateLimiter(name = "yookassa-cancel-refund")
    public YooKassaRefundResponse createRefund(
            String operationKey, String paymentId, YooKassaPaymentRequest.Amount amount
    ) {
        requirePaymentId(paymentId);
        YooKassaRefundResponse response = post("/v3/refunds", operationKey)
                .body(Map.of("payment_id", paymentId, "amount", amount))
                .retrieve()
                .body(YooKassaRefundResponse.class);
        return requireRefundStatus(response);
    }

    @CircuitBreaker(name = "yookassa")
    @RateLimiter(name = "yookassa-cancel-refund")
    public YooKassaRefundResponse getRefund(String refundId) {
        requireCredentials();
        YooKassaRefundResponse response = restClient.get()
                .uri("/v3/refunds/{refundId}", refundId)
                .headers(headers -> headers.setBasicAuth(shopId, secretKey))
                .retrieve()
                .body(YooKassaRefundResponse.class);
        return requireRefundStatus(response);
    }

    private YooKassaRefundResponse requireRefundStatus(YooKassaRefundResponse response) {
        if (response == null || response.status() == null || response.status().isBlank()) {
            throw new IllegalStateException("YooKassa did not return a refund status");
        }
        return response;
    }

    private RestClient.RequestBodySpec post(String path, String operationKey, Object... uriVariables) {
        requireCredentials();
        return restClient.post()
                .uri(path, uriVariables)
                .headers(headers -> headers.setBasicAuth(shopId, secretKey))
                .header("Idempotence-Key", operationKey)
                .contentType(MediaType.APPLICATION_JSON);
    }

    private void requirePaymentId(String paymentId) {
        if (paymentId == null || paymentId.isBlank()) {
            throw new IllegalArgumentException("YooKassa payment ID is required");
        }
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

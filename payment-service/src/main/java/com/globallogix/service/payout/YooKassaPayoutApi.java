package com.globallogix.service.payout;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.globallogix.dto.YooKassaPaymentRequest;
import com.globallogix.dto.YooKassaPaymentResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "payment.payout.enabled", havingValue = "true")
class YooKassaPayoutApi {
    private final RestClient restClient;

    YooKassaPayoutApi(RestClient.Builder builder,
                      @Value("${yookassa.base-url}") String baseUrl,
                      @Value("${yookassa.payout.agent-id}") String agentId,
                      @Value("${yookassa.payout.secret-key}") String secretKey) {
        if (agentId.isBlank() || secretKey.isBlank()) {
            throw new IllegalArgumentException("YooKassa payout gateway credentials are missing");
        }

        // Для обычных выплат используем реквизиты шлюза выплат.
        restClient = builder.baseUrl(baseUrl)
                .defaultHeaders(headers -> headers.setBasicAuth(agentId, secretKey))
                .build();
    }

    Response create(String operationKey, String payoutToken, BigDecimal amount, Long deliveryId) {
        var payoutAmount = new YooKassaPaymentRequest.Amount(amount, "RUB");
        var metadata = Map.of("delivery_id", deliveryId.toString());
        var body = Map.of("amount", payoutAmount, "payout_token", payoutToken,
                "description", "Выплата за доставку #" + deliveryId, "metadata", metadata);

        return restClient.post().uri("/v3/payouts")
                .header("Idempotence-Key", operationKey)
                .body(body)
                .retrieve().body(Response.class);
    }

    Response get(String payoutId) {
        return restClient.get().uri("/v3/payouts/{payoutId}", payoutId)
                .retrieve().body(Response.class);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(String id, String status, YooKassaPaymentResponse.Amount amount) {}
}

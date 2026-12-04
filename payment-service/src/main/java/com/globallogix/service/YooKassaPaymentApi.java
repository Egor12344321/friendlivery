package com.globallogix.service;

import com.globallogix.dto.YooKassaPaymentRequest;
import com.globallogix.dto.YooKassaPaymentResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.function.Supplier;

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

    public YooKassaPaymentResponse createPayment(
            String operationKey,
            YooKassaPaymentRequest request
    ) {
        if (shopId.isBlank() || secretKey.isBlank()) {
            throw new IllegalStateException("YooKassa credentials are missing");
        }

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
}
package com.globallogix.delivery.client;

import com.globallogix.delivery.exceptions.custom_exceptions.PaymentHoldUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
@Slf4j
public class PickupPaymentClient {
    private final RestClient restClient;
    private final String pickupToken;

    public PickupPaymentClient(RestClient.Builder builder,
                               @Value("${PAYMENT_SERVICE_URL:http://payment-service:8080}") String baseUrl,
                               @Value("${PAYMENT_PICKUP_TOKEN:}") String pickupToken) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(2000);
        requestFactory.setReadTimeout(3000);
        this.restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.pickupToken = pickupToken;
    }

    public Result captureForPickup(Long deliveryId, Long courierId) {
        if (pickupToken.isBlank()) {
            log.error("Pickup payment token is missing: deliveryId={}", deliveryId);
            throw new PaymentHoldUnavailableException();
        }

        try {
            var status = restClient.post()
                    .uri("/internal/payments/deliveries/{deliveryId}/pickup-capture?courierId={courierId}",
                            deliveryId, courierId)
                    .header("X-Payment-Pickup-Token", pickupToken)
                    .retrieve()
                    .body(Result.class);
            if (status == null) {
                throw new RestClientException("Payment service returned an empty pickup response");
            }
            return status;
        } catch (RestClientException e) {
            log.warn("Pickup payment result unavailable: deliveryId={}, errorType={}",
                    deliveryId, e.getClass().getSimpleName());
            throw new PaymentHoldUnavailableException();
        }
    }

    public enum Result { CAPTURED, PAYMENT_REQUIRED, NEW_LINK_REQUESTED }
}

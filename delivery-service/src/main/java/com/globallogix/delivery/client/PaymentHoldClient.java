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
public class PaymentHoldClient {
    private final RestClient restClient;

    public PaymentHoldClient(RestClient.Builder builder,
                             @Value("${PAYMENT_SERVICE_URL:http://payment-service:8080}") String baseUrl) {
        var requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(2000);
        requestFactory.setReadTimeout(3000);
        this.restClient = builder.baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    public boolean hasActiveHold(Long deliveryId) {
        try {
            var active = restClient.get()
                    .uri("/internal/payments/deliveries/{deliveryId}/active-hold", deliveryId)
                    .retrieve()
                    .body(Boolean.class);
            if (active == null) {
                throw new RestClientException("Payment service returned an empty hold response");
            }
            return active;
        } catch (RestClientException e) {
            log.warn("Pickup hold verification unavailable: deliveryId={}, errorType={}",
                    deliveryId, e.getClass().getSimpleName());
            throw new PaymentHoldUnavailableException();
        }
    }
}

package com.globallogix.service;


import lombok.extern.slf4j.Slf4j;
import com.globallogix.dto.YooKassaPaymentRequest;
import com.globallogix.dto.YooKassaPaymentResponse;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

@Component
@Slf4j
public class YokassaClient implements PaymentProvider {

    @Override
    public Confirmation createPayment(String operationKey, BigDecimal amount, String description,
                                      Map<String, String> metadata) {
        YooKassaPaymentRequest request = new YooKassaPaymentRequest(amount,
                new YooKassaPaymentRequest.Confirmation("redirect", "https://friendlivery.ru/success"),
                description, metadata);
        YooKassaPaymentResponse response = createPayment(operationKey, request);
        return new Confirmation(response.id(), response.confirmation().confirmationUrl(), response.description());
    }

    private YooKassaPaymentResponse createPayment(String operationKey, YooKassaPaymentRequest request) {
        log.info("Creating payment in YooKassa: {}", request.description());

        String externalId = "yk_" + UUID.nameUUIDFromBytes(operationKey.getBytes(StandardCharsets.UTF_8));
        String confirmationUrl = "http://localhost:8080/mock/yookassa/payment/" + externalId;

        return new YooKassaPaymentResponse(
                externalId,                    // ID в системе ЮKassa
                "pending",
                false,
                request.amount(),
                new YooKassaPaymentResponse.Confirmation("redirect", confirmationUrl),
                java.time.Instant.now(),
                request.description(),
                request.metadata()
        );
    }

    @Override
    public void capturePayment(String operationKey, String paymentId, BigDecimal price) {
        log.info("CAPTURING payment: key={}, id={}, amount={}", operationKey, paymentId, price);
    }

    @Override
    public void cancelPayment(String operationKey, String paymentId) {
        log.info("CANCELLING payment: key={}, id={}", operationKey, paymentId);
    }

    @Override
    public void refundPayment(String operationKey, String paymentId, BigDecimal amount) {
        log.info("REFUNDING payment: key={}, id={}, amount={}", operationKey, paymentId, amount);
    }

    @Override
    public void payoutToCourier(String operationKey, Long courierId, BigDecimal amount) {
        log.info("PAYOUT to courier: key={}, id={}, amount={}", operationKey, courierId, amount);
    }

}

package com.globallogix.service;

import com.globallogix.dto.YooKassaPaymentRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

@Component
public class YokassaClient implements PaymentProvider {
    private final YooKassaPaymentApi paymentApi;
    private final String returnUrl;

    public YokassaClient(
            YooKassaPaymentApi paymentApi,
            @Value("${YOOKASSA_RETURN_URL:https://example.com/}") String returnUrl
    ) {
        this.paymentApi = paymentApi;
        this.returnUrl = returnUrl;
    }

    @Override
    public Confirmation createPayment(String operationKey, BigDecimal amount, String description,
                                      Map<String, String> metadata) {
        var request = new YooKassaPaymentRequest(
                new YooKassaPaymentRequest.Amount(amount.setScale(2, RoundingMode.UNNECESSARY), "RUB"),
                false,
                new YooKassaPaymentRequest.Confirmation("redirect", returnUrl),
                description,
                metadata
        );

        var response = paymentApi.createPayment(operationKey, request);
        var confirmation = response.confirmation();
        if (response.id() == null || response.id().isBlank()
                || confirmation == null || confirmation.confirmationUrl() == null
                || confirmation.confirmationUrl().isBlank()) {
            throw new IllegalStateException("YooKassa did not return a payment ID and confirmation URL");
        }
        return new Confirmation(response.id(), confirmation.confirmationUrl(), description);
    }

    @Override
    public String getPaymentStatus(String paymentId) {
        return paymentApi.getPaymentStatus(paymentId);
    }

    @Override
    public void capturePayment(String operationKey, String paymentId, BigDecimal amount) {
        throw new UnsupportedOperationException("YooKassa capture is not implemented");
    }

    @Override
    public void cancelPayment(String operationKey, String paymentId) {
        throw new UnsupportedOperationException("YooKassa cancellation is not implemented");
    }

    @Override
    public void refundPayment(String operationKey, String paymentId, BigDecimal amount) {
        throw new UnsupportedOperationException("YooKassa refund is not implemented");
    }

    @Override
    public void payoutToCourier(String operationKey, Long courierId, BigDecimal amount) {
        throw new UnsupportedOperationException("YooKassa courier payout is not implemented");
    }
}

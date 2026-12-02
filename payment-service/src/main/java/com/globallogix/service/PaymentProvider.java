package com.globallogix.service;

import java.math.BigDecimal;
import java.util.Map;

public interface PaymentProvider {

    Confirmation createPayment(String operationKey, BigDecimal amount, String description, Map<String, String> metadata);

    void capturePayment(String paymentId, BigDecimal amount);

    void cancelPayment(String paymentId);

    void refundPayment(String paymentId, BigDecimal amount);

    void payoutToCourier(Long courierId, BigDecimal amount);

    record Confirmation(String id, String confirmationUrl, String description) {}
}

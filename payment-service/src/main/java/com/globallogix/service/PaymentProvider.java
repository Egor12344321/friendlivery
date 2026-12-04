package com.globallogix.service;

import java.math.BigDecimal;
import java.util.Map;

public interface PaymentProvider {

    Confirmation createPayment(String operationKey, BigDecimal amount, String description, Map<String, String> metadata);

    String getPaymentStatus(String paymentId);

    boolean hasActiveHold(String paymentId, BigDecimal amount);

    void capturePayment(String operationKey, String paymentId, BigDecimal amount);

    void cancelPayment(String operationKey, String paymentId);

    void refundPayment(String operationKey, String paymentId, BigDecimal amount);

    void payoutToCourier(String operationKey, Long courierId, BigDecimal amount);

    record Confirmation(String id, String confirmationUrl, String description) {}
}

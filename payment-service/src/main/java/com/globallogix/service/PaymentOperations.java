package com.globallogix.service;

import java.math.BigDecimal;

public interface PaymentOperations {

    void createPayment(Long deliveryId, Long senderId, BigDecimal amount);
    boolean hasActiveHold(Long deliveryId);

    void captureFunds(Long deliveryId, Long courierId, BigDecimal amount);

    void refundFunds(Long deliveryId, Long senderId, BigDecimal amount);
}

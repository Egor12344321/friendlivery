package com.globallogix.service;

import java.math.BigDecimal;

public interface PaymentOperations {

    void createPayment(Long deliveryId, Long senderId, BigDecimal amount);

    void captureFunds(Long deliveryId, Long courierId, BigDecimal amount);

    void refundFunds(Long deliveryId, BigDecimal amount);
}

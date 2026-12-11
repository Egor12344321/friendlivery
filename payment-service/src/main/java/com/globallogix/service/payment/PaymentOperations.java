package com.globallogix.service.payment;

import java.math.BigDecimal;

public interface PaymentOperations {

    void createPayment(Long deliveryId, Long senderId, BigDecimal amount);
    boolean hasActiveHold(Long deliveryId);

    PickupPaymentStatus captureForPickup(Long deliveryId, Long courierId);

    void captureFunds(Long deliveryId, Long courierId, BigDecimal amount);

    void refundFunds(Long deliveryId, Long senderId, BigDecimal amount);

    enum PickupPaymentStatus { CAPTURED, PAYMENT_REQUIRED, NEW_LINK_REQUESTED }
}

package com.globallogix.service;

public interface PaymentNotificationPublisher {

    void publishPaymentLink(Long senderId, String confirmationUrl, Long deliveryId);
}

package com.globallogix.service.notification;

public interface PaymentNotificationPublisher {

    /** Returns after Kafka confirms the send. Throws if the send fails. */
    void publishPaymentLink(Long senderId, String confirmationUrl, Long deliveryId);
}

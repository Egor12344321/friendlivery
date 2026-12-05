package com.globallogix.service;

public interface DeliveryEmailNotifications {

    void sendDeliveryCreated(Long deliveryId, String email);

    void sendMatchedDelivery(Long deliveryId, String courierEmail);

    void sendDeliveryAssignedToSender(Long deliveryId, String senderEmail);

    void sendDeliveryAssignedToCourier(Long deliveryId, String courierEmail);

    void sendHandoverConfirmedToSender(Long deliveryId, String email);

    void sendHandoverConfirmedToCourier(Long deliveryId, String email);

    void sendDeliveryCompletedToSender(Long deliveryId, String email);

    void sendDeliveryCompletedToCourier(Long deliveryId, String email);

    void sendDeliveryCancelled(Long deliveryId, String email);

    void sendDeliveryCancelledToCourier(Long deliveryId, String email);

    void sendPaymentUrl(Long deliveryId, String senderEmail, String confirmationUrl);
}

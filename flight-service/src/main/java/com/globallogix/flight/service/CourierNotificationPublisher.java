package com.globallogix.flight.service;

public interface CourierNotificationPublisher {

    void notifyMatchedCourier(Long courierId, DeliveryMatchRequest delivery);
}

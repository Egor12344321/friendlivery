package com.globallogix.flight.service;

import java.util.List;

public interface CourierNotificationPublisher {

    void notifyMatchedCouriers(List<Long> courierIds, DeliveryMatchRequest delivery);
}

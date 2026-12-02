package com.globallogix.delivery.service;

import com.globallogix.delivery.dto.response.DeliveryResponse;

public interface DeliveryLifecycle {

    DeliveryResponse assignToDelivery(Long courierId, Long deliveryId);

    void deleteDelivery(Long deliveryId, Long userId);

    DeliveryResponse confirmDeliveryBySender(Long deliveryId, Long senderId);

    DeliveryResponse confirmDeliveryByCourier(Long deliveryId, Long courierId);

    DeliveryResponse confirmDelivery(Long deliveryId, Long courierId);

    DeliveryResponse confirmArriveDelivery(Long deliveryId, Long senderId);
}

package com.globallogix.delivery.service;

import com.globallogix.delivery.dto.response.AvailableDeliveryResponse;
import com.globallogix.delivery.dto.response.DeliveryResponse;
import com.globallogix.delivery.entity.Delivery;
import com.globallogix.delivery.entity.DeliveryStatus;

import java.util.List;

public interface DeliveryQueries {

    DeliveryResponse getDelivery(Long deliveryId, Long userId);

    List<DeliveryResponse> getUserDeliveries(Long userId);

    List<AvailableDeliveryResponse> findAvailableDeliveries();

    List<Delivery> findUnassignedDeliveries(DeliveryStatus status);
}

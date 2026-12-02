package com.globallogix.delivery.service;

import com.globallogix.delivery.dto.request.DeliveryRequest;
import com.globallogix.delivery.dto.response.DeliveryResponse;

public interface DeliveryCreator {

    DeliveryResponse createDelivery(DeliveryRequest request, Long senderId);
}

package com.globallogix.flight.service;

import com.globallogix.flight.dto.DeliveryDto;

import java.util.List;

public interface DeliveryAvailability {

    List<DeliveryDto> getAvailableDeliveries();
}

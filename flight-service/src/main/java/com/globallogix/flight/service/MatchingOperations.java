package com.globallogix.flight.service;

import com.globallogix.flight.dto.DeliveryDto;

import java.util.List;

public interface MatchingOperations {

    List<DeliveryDto> findMatchingDeliveries(Long courierId);

    void findMatchingCouriers(DeliveryMatchRequest delivery);
}

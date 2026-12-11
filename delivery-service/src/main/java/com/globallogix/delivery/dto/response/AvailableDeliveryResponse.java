package com.globallogix.delivery.dto.response;

import com.globallogix.delivery.entity.DeliveryStatus;

import java.math.BigDecimal;
import java.time.LocalDate;

public record AvailableDeliveryResponse(
        Long id,
        String fromAirport,
        String toAirport,
        LocalDate desiredDate,
        LocalDate deliveryDeadline,
        Double weight,
        String dimensions,
        BigDecimal price,
        DeliveryStatus status
) {
}

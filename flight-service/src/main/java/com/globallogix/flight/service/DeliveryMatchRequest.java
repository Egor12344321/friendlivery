package com.globallogix.flight.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record DeliveryMatchRequest(
        String eventType,
        Long deliveryId,
        LocalDateTime timestamp,
        Long senderId,
        BigDecimal price,
        String fromAirport,
        String toAirport,
        LocalDate deliveryDeadline,
        Double weight
) {}

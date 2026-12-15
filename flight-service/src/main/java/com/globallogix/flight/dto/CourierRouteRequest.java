package com.globallogix.flight.dto;


import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;


public record CourierRouteRequest (
        @NotBlank String departureAirport,
        @NotBlank String arrivalAirport,
        Integer priority,
        @NotNull @Future LocalDate flightDate
) {
}

package com.globallogix.flight.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

@Data
public class CreateCourierProfileRequest {
    @NotNull
    @Positive
    private Double maxWeight;
    private String preferredAirlines;
    private boolean notificationEnabled;
    private String contactPreference;

}

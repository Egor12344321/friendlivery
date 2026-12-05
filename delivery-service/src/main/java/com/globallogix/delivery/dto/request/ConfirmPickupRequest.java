package com.globallogix.delivery.dto.request;

import jakarta.validation.constraints.NotBlank;

public record ConfirmPickupRequest(@NotBlank String token) {}

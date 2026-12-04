package com.globallogix.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record YooKassaPaymentResponse(
        String id,
        String status,
        Confirmation confirmation,
        String description,
        Amount amount,
        @JsonProperty("expires_at") Instant expiresAt
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Amount(BigDecimal value, String currency) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Confirmation(
            @JsonProperty("confirmation_url") String confirmationUrl
    ) {}
}

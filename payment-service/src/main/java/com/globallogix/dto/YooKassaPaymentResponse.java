package com.globallogix.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record YooKassaPaymentResponse(
        String id,
        String status,
        Confirmation confirmation,
        String description
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Confirmation(
            @JsonProperty("confirmation_url") String confirmationUrl
    ) {}
}

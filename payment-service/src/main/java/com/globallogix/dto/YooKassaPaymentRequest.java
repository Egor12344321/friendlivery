package com.globallogix.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.util.Map;

public record YooKassaPaymentRequest(
        Amount amount,
        boolean capture,
        Confirmation confirmation,
        String description,
        Map<String, String> metadata
) {
    public record Amount(
            @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal value,
            String currency
    ) {}

    public record Confirmation(
            String type,
            @JsonProperty("return_url") String returnUrl
    ) {}
}
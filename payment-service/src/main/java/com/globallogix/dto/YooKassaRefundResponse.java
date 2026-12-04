package com.globallogix.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record YooKassaRefundResponse(
        String id,
        @JsonProperty("payment_id") String paymentId,
        String status,
        YooKassaPaymentResponse.Amount amount
) {}

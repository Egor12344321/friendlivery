package com.globallogix.controller;

import com.globallogix.service.PaymentOperations;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class PaymentHoldController {
    private final PaymentOperations payments;

    @GetMapping("/internal/payments/deliveries/{deliveryId}/active-hold")
    boolean hasActiveHold(@PathVariable Long deliveryId) {
        return payments.hasActiveHold(deliveryId);
    }
}

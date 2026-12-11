package com.globallogix.controller;

import com.globallogix.service.payment.PaymentOperations;
import com.globallogix.service.payment.PaymentOperations.PickupPaymentStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
class PaymentHoldController {
    private final PaymentOperations payments;
    private final String pickupToken;

    PaymentHoldController(PaymentOperations payments, @Value("${payment.pickup.token}") String pickupToken) {
        this.payments = payments;
        this.pickupToken = pickupToken;
    }

    @GetMapping("/internal/payments/deliveries/{deliveryId}/active-hold")
    boolean hasActiveHold(@PathVariable Long deliveryId) {
        return payments.hasActiveHold(deliveryId);
    }

    @PostMapping("/internal/payments/deliveries/{deliveryId}/pickup-capture")
    PickupPaymentStatus captureForPickup(@PathVariable Long deliveryId, @RequestParam Long courierId,
                                         @RequestHeader("X-Payment-Pickup-Token") String callerToken) {
        if (pickupToken.isBlank() || !MessageDigest.isEqual(pickupToken.getBytes(StandardCharsets.UTF_8),
                callerToken.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }

        return payments.captureForPickup(deliveryId, courierId);
    }
}

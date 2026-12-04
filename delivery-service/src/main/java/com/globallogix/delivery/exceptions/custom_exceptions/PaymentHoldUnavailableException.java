package com.globallogix.delivery.exceptions.custom_exceptions;

public class PaymentHoldUnavailableException extends RuntimeException {
    public PaymentHoldUnavailableException() {
        super("Could not verify payment authorization. Try again.");
    }
}

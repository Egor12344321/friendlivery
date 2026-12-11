package com.globallogix.delivery.exceptions.custom_exceptions;

public class PaymentHoldUnavailableException extends RuntimeException {
    public PaymentHoldUnavailableException() {
        super("Pickup payment result is unavailable. Try again before accepting the parcel.");
    }
}

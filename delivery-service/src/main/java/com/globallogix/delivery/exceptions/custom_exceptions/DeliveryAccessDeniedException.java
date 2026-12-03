package com.globallogix.delivery.exceptions.custom_exceptions;

public class DeliveryAccessDeniedException extends RuntimeException {
    public DeliveryAccessDeniedException() {
        super("Not authorized");
    }
}

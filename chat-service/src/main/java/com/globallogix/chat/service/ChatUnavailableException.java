package com.globallogix.chat.service;

public class ChatUnavailableException extends RuntimeException {
    public ChatUnavailableException(Long deliveryId) {
        super("Чат доставки " + deliveryId + " недоступен");
    }
}

package com.globallogix.chat.service;

public enum ChatEvent {
    CHAT_CREATED("Чат для обсуждения доставки создан"),
    DELIVERY_PICKED_UP("Посылка передана курьеру"),
    DELIVERY_COMPLETED("Доставка завершена!");

    private final String message;

    ChatEvent(String message) {
        this.message = message;
    }

    public String message() {
        return message;
    }
}

package com.globallogix.chat.websocket;

final class ChatDestinations {
    private static final String DELIVERY_PREFIX = "/topic/chat/";

    private ChatDestinations() {
    }

    static String forDelivery(Long deliveryId) {
        return DELIVERY_PREFIX + deliveryId;
    }

    static Long deliveryId(String destination) {
        if (destination == null || !destination.startsWith(DELIVERY_PREFIX)) {
            throw new IllegalArgumentException("Адрес подписки должен указывать на один чат");
        }

        Long deliveryId = Long.valueOf(destination.substring(DELIVERY_PREFIX.length()));
        if (deliveryId <= 0 || !forDelivery(deliveryId).equals(destination)) {
            throw new IllegalArgumentException("Некорректный адрес подписки");
        }
        return deliveryId;
    }
}

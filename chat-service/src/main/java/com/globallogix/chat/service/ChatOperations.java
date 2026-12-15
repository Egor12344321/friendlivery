package com.globallogix.chat.service;

public interface ChatOperations {
    void recordDeliveryEvent(Long deliveryId, Long senderId, Long courierId, ChatEvent event);
}

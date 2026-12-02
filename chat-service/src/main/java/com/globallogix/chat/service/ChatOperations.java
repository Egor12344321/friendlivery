package com.globallogix.chat.service;

public interface ChatOperations {

    void createChat(Long deliveryId, Long senderId, Long courierId);

    void sendSystemMessage(Long deliveryId, String messageText);
}

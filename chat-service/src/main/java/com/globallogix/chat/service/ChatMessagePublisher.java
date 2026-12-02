package com.globallogix.chat.service;

import com.globallogix.chat.entity.ChatMessage;

public interface ChatMessagePublisher {

    void publish(Long deliveryId, ChatMessage message);
}

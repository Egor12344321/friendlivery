package com.globallogix.chat.websocket;

import com.globallogix.chat.entity.ChatMessage;
import com.globallogix.chat.service.ChatMessagePublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class StompChatMessagePublisher implements ChatMessagePublisher {

    private final SimpMessagingTemplate messaging;

    @Override
    public void publish(Long deliveryId, ChatMessage message) {
        messaging.convertAndSend("/topic/chat/" + deliveryId, message);
    }
}

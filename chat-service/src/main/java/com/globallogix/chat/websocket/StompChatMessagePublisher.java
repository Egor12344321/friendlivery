package com.globallogix.chat.websocket;

import com.globallogix.chat.dto.ChatMessageResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class StompChatMessagePublisher {

    private final SimpMessagingTemplate messaging;

    @TransactionalEventListener
    public void publish(ChatMessageResponse message) {
        // Сообщение уже в истории. При сбое WebSocket его можно дочитать через HTTP.
        try {
            messaging.convertAndSend(ChatDestinations.forDelivery(message.deliveryId()), message);
        } catch (RuntimeException failure) {
            log.warn("Не удалось отправить сообщение в WebSocket: deliveryId={}, messageId={}",
                    message.deliveryId(), message.id(), failure);
        }
    }
}

package com.globallogix.chat.websocket;

import com.globallogix.chat.service.ChatService;
import com.globallogix.chat.service.ChatUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ChatSocketAccess implements ChannelInterceptor {
    private final ChatSocketTickets tickets;
    private final ChatService chatService;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor headers = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (headers == null || headers.getCommand() == null) {
            return message;
        }

        switch (headers.getCommand()) {
            case CONNECT, STOMP -> connect(headers);
            case SUBSCRIBE -> subscribe(headers);
            case UNSUBSCRIBE, DISCONNECT -> { }
            default -> throw new MessagingException("WebSocket чата поддерживает только получение сообщений");
        }
        return message;
    }

    private void connect(StompHeaderAccessor headers) {
        if (headers.getUser() != null) {
            throw new MessagingException("Сессия чата уже открыта");
        }

        String ticket = headers.getFirstNativeHeader("X-Chat-Ticket");
        headers.removeNativeHeader("X-Chat-Ticket");

        Long userId = tickets.redeem(ticket);
        headers.setUser(userId::toString);
        log.debug("Подключён WebSocket чата: userId={}", userId);
    }

    private void subscribe(StompHeaderAccessor headers) {
        if (headers.getUser() == null) {
            throw new MessagingException("Требуется подключение к чату");
        }

        try {
            Long deliveryId = ChatDestinations.deliveryId(headers.getDestination());
            Long userId = Long.valueOf(headers.getUser().getName());
            chatService.requireParticipant(deliveryId, userId);
        } catch (IllegalArgumentException | ChatUnavailableException failure) {
            log.debug("Подписка на чат отклонена: user={}", headers.getUser().getName());
            throw new MessagingException("Чат недоступен");
        }
    }
}

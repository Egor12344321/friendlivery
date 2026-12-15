package com.globallogix.chat.websocket;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.MessagingException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class ChatSocketTickets {
    private static final String KEY_PREFIX = "chat:socket-ticket:";

    private final StringRedisTemplate redis;

    @Value("${chat.websocket.ticket-ttl-seconds}")
    private long ttlSeconds;

    public String issue(Long userId) {
        String ticket = UUID.randomUUID().toString();
        redis.opsForValue().set(KEY_PREFIX + ticket, userId.toString(), Duration.ofSeconds(ttlSeconds));
        return ticket;
    }

    Long redeem(String ticket) {
        if (ticket == null || ticket.length() != 36) {
            throw new MessagingException("Требуется билет подключения к чату");
        }

        // Чтение и удаление одним вызовом делают билет одноразовым.
        String userId = redis.opsForValue().getAndDelete(KEY_PREFIX + ticket);
        if (userId == null) {
            throw new MessagingException("Билет подключения истёк или уже использован");
        }
        return Long.valueOf(userId);
    }
}

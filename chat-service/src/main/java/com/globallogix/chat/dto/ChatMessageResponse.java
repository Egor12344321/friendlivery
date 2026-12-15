package com.globallogix.chat.dto;

import com.globallogix.chat.entity.ChatMessage;

import java.time.LocalDateTime;

public record ChatMessageResponse(Long id, Long deliveryId, Long senderId, String text,
                                  ChatMessage.MessageType type, LocalDateTime createdAt) {
    public static ChatMessageResponse from(Long deliveryId, ChatMessage message) {
        return new ChatMessageResponse(message.getId(), deliveryId, message.getSenderId(),
                message.getMessageText(), message.getMessageType(), message.getCreatedAt());
    }
}

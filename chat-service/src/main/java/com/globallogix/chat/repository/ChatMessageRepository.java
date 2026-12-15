package com.globallogix.chat.repository;

import com.globallogix.chat.entity.ChatMessage;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {
    List<ChatMessage> findByChatIdOrderByIdAsc(Long chatId, Pageable page);

    boolean existsByChatIdAndSystemEvent(Long chatId, String systemEvent);
}

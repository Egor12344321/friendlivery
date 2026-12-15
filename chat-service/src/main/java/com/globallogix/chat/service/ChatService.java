package com.globallogix.chat.service;

import com.globallogix.chat.dto.ChatMessageResponse;
import com.globallogix.chat.entity.Chat;
import com.globallogix.chat.entity.ChatMessage;
import com.globallogix.chat.repository.ChatMessageRepository;
import com.globallogix.chat.repository.ChatRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class ChatService implements ChatOperations {
    private static final int HISTORY_PAGE_SIZE = 50;

    private final ChatRepository chatRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final ApplicationEventPublisher events;

    @Transactional
    public ChatMessageResponse sendMessage(Long deliveryId, Long userId, String text) {
        Chat chat = findParticipantChat(deliveryId, userId);

        var message = new ChatMessage();
        message.setChat(chat);
        message.setSenderId(userId);
        message.setMessageText(text);
        message.setMessageType(ChatMessage.MessageType.MESSAGE);

        return saveMessage(message);
    }

    @Transactional(readOnly = true)
    public List<ChatMessageResponse> getChatHistory(Long deliveryId, Long userId, int page) {
        Chat chat = findParticipantChat(deliveryId, userId);
        return chatMessageRepository.findByChatIdOrderByIdAsc(chat.getId(), PageRequest.of(page, HISTORY_PAGE_SIZE))
                .stream()
                .map(message -> ChatMessageResponse.from(deliveryId, message))
                .toList();
    }

    public void requireParticipant(Long deliveryId, Long userId) {
        findParticipantChat(deliveryId, userId);
    }

    private Chat findParticipantChat(Long deliveryId, Long userId) {
        return chatRepository.findByDeliveryId(deliveryId)
                .filter(chat -> chat.getSenderId().equals(userId) || chat.getCourierId().equals(userId))
                .orElseThrow(() -> new ChatUnavailableException(deliveryId));
    }

    @Override
    @Transactional
    public void recordDeliveryEvent(Long deliveryId, Long senderId, Long courierId, ChatEvent event) {
        if (deliveryId == null || senderId == null || courierId == null) {
            throw new IllegalArgumentException("В событии доставки не хватает идентификаторов чата");
        }

        // Разные топики Kafka могут прийти в любом порядке. В каждом событии уже есть участники.
        chatRepository.insertIfMissing(deliveryId, senderId, courierId);
        Chat chat = chatRepository.findForUpdate(deliveryId)
                .orElseThrow(() -> new IllegalStateException("Чат не найден после создания: " + deliveryId));
        if (!chat.getSenderId().equals(senderId) || !chat.getCourierId().equals(courierId)) {
            throw new IllegalArgumentException("Участники события не совпадают с участниками чата " + deliveryId);
        }

        // Блокировка строки чата защищает проверку и сохранение от одновременного повтора события.
        saveSystemMessageOnce(chat, ChatEvent.CHAT_CREATED);
        if (event != ChatEvent.CHAT_CREATED) {
            saveSystemMessageOnce(chat, event);
        }
    }

    private void saveSystemMessageOnce(Chat chat, ChatEvent event) {
        if (chatMessageRepository.existsByChatIdAndSystemEvent(chat.getId(), event.name())) {
            log.debug("Событие чата уже обработано: deliveryId={}, event={}", chat.getDeliveryId(), event);
            return;
        }

        var message = new ChatMessage();
        message.setChat(chat);
        message.setMessageText(event.message());
        message.setMessageType(ChatMessage.MessageType.SYSTEM);
        message.setSystemEvent(event.name());

        saveMessage(message);
    }

    private ChatMessageResponse saveMessage(ChatMessage message) {
        ChatMessage saved = chatMessageRepository.save(message);
        ChatMessageResponse response = ChatMessageResponse.from(saved.getChat().getDeliveryId(), saved);
        events.publishEvent(response);
        log.debug("Сообщение записано: deliveryId={}, messageId={}, type={}",
                response.deliveryId(), response.id(), response.type());
        return response;
    }
}

package com.globallogix.chat;

import com.globallogix.chat.dto.ChatMessageResponse;
import com.globallogix.chat.entity.Chat;
import com.globallogix.chat.entity.ChatMessage;
import com.globallogix.chat.repository.ChatMessageRepository;
import com.globallogix.chat.repository.ChatRepository;
import com.globallogix.chat.service.ChatEvent;
import com.globallogix.chat.service.ChatService;
import com.globallogix.chat.service.ChatUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {
    @Mock
    private ChatRepository chats;
    @Mock
    private ChatMessageRepository messages;
    @Mock
    private ApplicationEventPublisher events;
    @InjectMocks
    private ChatService chatService;
    private Chat chat;

    @BeforeEach
    void setUp() {
        chat = new Chat();
        chat.setId(8L);
        chat.setDeliveryId(20L);
        chat.setSenderId(11L);
        chat.setCourierId(12L);
    }

    @Test
    void rejectsHistoryAndSendingForNonParticipant() {
        when(chats.findByDeliveryId(20L)).thenReturn(Optional.of(chat));

        assertThatThrownBy(() -> chatService.getChatHistory(20L, 99L, 0))
                .isInstanceOf(ChatUnavailableException.class);
        assertThatThrownBy(() -> chatService.sendMessage(20L, 99L, "Привет"))
                .isInstanceOf(ChatUnavailableException.class);
        verifyNoInteractions(messages, events);
    }

    @Test
    void returnsSystemMessageToParticipantReadingHistory() {
        ChatMessage message = new ChatMessage();
        message.setMessageText("Доставка завершена!");
        message.setMessageType(ChatMessage.MessageType.SYSTEM);
        when(chats.findByDeliveryId(20L)).thenReturn(Optional.of(chat));
        when(messages.findByChatIdOrderByIdAsc(8L, PageRequest.of(0, 50))).thenReturn(List.of(message));

        assertThat(chatService.getChatHistory(20L, 12L, 0)).singleElement().satisfies(response -> {
            assertThat(response.senderId()).isNull();
            assertThat(response.text()).isEqualTo("Доставка завершена!");
        });
    }

    @Test
    void recordsSystemMessagesOnceEvenWhenPickupArrivesBeforeAssignment() {
        when(chats.findForUpdate(20L)).thenReturn(Optional.of(chat));
        when(messages.save(any(ChatMessage.class))).thenAnswer(call -> call.getArgument(0));
        when(messages.existsByChatIdAndSystemEvent(anyLong(), anyString())).thenReturn(false, false, true, true, true);

        chatService.recordDeliveryEvent(20L, 11L, 12L, ChatEvent.DELIVERY_PICKED_UP);
        chatService.recordDeliveryEvent(20L, 11L, 12L, ChatEvent.CHAT_CREATED);
        chatService.recordDeliveryEvent(20L, 11L, 12L, ChatEvent.DELIVERY_PICKED_UP);

        var saved = ArgumentCaptor.forClass(ChatMessage.class);
        verify(messages, times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(ChatMessage::getSystemEvent)
                .containsExactly("CHAT_CREATED", "DELIVERY_PICKED_UP");
        assertThat(saved.getAllValues()).extracting(ChatMessage::getSenderId).containsOnlyNulls();
        verify(events, times(2)).publishEvent(any(ChatMessageResponse.class));
    }
}

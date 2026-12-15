package com.globallogix.chat.websocket;

import com.globallogix.chat.service.ChatService;
import com.globallogix.chat.service.ChatUnavailableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ChatSocketAccessTest {
    @Mock
    private ChatSocketTickets tickets;
    @Mock
    private ChatService chats;
    @Mock
    private MessageChannel channel;
    @InjectMocks
    private ChatSocketAccess access;

    @Test
    void authenticatesConnectAndRemovesTheTicketHeader() {
        var headers = StompHeaderAccessor.create(StompCommand.CONNECT);
        headers.setNativeHeader("X-Chat-Ticket", "issued-ticket");
        when(tickets.redeem("issued-ticket")).thenReturn(11L);

        access.preSend(frame(headers), channel);

        assertThat(headers.getUser().getName()).isEqualTo("11");
        assertThat(headers.getFirstNativeHeader("X-Chat-Ticket")).isNull();
    }

    @Test
    void checksParticipationBeforeAcceptingSubscription() {
        var headers = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        headers.setUser(() -> "11");
        headers.setDestination("/topic/chat/20");

        access.preSend(frame(headers), channel);

        verify(chats).requireParticipant(20L, 11L);
    }

    @Test
    void rejectsSubscriptionByNonParticipant() {
        var headers = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        headers.setUser(() -> "11");
        headers.setDestination("/topic/chat/20");
        doThrow(new ChatUnavailableException(20L)).when(chats).requireParticipant(20L, 11L);

        assertThatThrownBy(() -> access.preSend(frame(headers), channel))
                .isInstanceOf(MessagingException.class);
    }

    @Test
    void rejectsClientPublicationsAndUnauthenticatedSubscriptions() {
        var publication = StompHeaderAccessor.create(StompCommand.SEND);
        publication.setUser(() -> "11");
        publication.setDestination("/topic/chat/20");
        var subscription = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        subscription.setDestination("/topic/chat/20");

        assertThatThrownBy(() -> access.preSend(frame(publication), channel))
                .isInstanceOf(MessagingException.class);
        assertThatThrownBy(() -> access.preSend(frame(subscription), channel))
                .isInstanceOf(MessagingException.class);
        verifyNoInteractions(chats);
    }

    private Message<byte[]> frame(StompHeaderAccessor headers) {
        headers.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }
}

package com.globallogix.chat;

import com.globallogix.chat.controller.ChatController;
import com.globallogix.chat.service.ChatService;
import com.globallogix.chat.service.ChatUnavailableException;
import com.globallogix.chat.websocket.ChatSocketTickets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ChatControllerTest {
    @Mock
    private ChatService chats;
    @Mock
    private ChatSocketTickets tickets;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ChatController(chats, tickets)).build();
    }

    @Test
    void sendsTextOnBehalfOfTheAuthenticatedUser() throws Exception {
        mvc.perform(post("/api/chats/20/messages")
                        .header("X-User-Id", 11L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text": "Добрый день"}
                                """))
                .andExpect(status().isCreated());

        verify(chats).sendMessage(20L, 11L, "Добрый день");
    }

    @Test
    void validatesTextBeforeSending() throws Exception {
        mvc.perform(post("/api/chats/20/messages")
                        .header("X-User-Id", 11L)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"text": " "}
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(chats);
    }

    @Test
    void hidesHistoryFromNonParticipants() throws Exception {
        when(chats.getChatHistory(20L, 99L, 0)).thenThrow(new ChatUnavailableException(20L));

        mvc.perform(get("/api/chats/20/messages").header("X-User-Id", 99L))
                .andExpect(status().isNotFound());
    }
}

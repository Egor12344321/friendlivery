package com.globallogix.chat.controller;

import com.globallogix.chat.dto.ChatMessageResponse;
import com.globallogix.chat.service.ChatService;
import com.globallogix.chat.service.ChatUnavailableException;
import com.globallogix.chat.websocket.ChatSocketTickets;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/chats")
@RequiredArgsConstructor
public class ChatController {
    private final ChatService chatService;
    private final ChatSocketTickets socketTickets;

    @GetMapping("/{deliveryId}/messages")
    public List<ChatMessageResponse> getMessages(@PathVariable Long deliveryId,
                                                  @RequestHeader("X-User-Id") Long userId,
                                                  @RequestParam(defaultValue = "0") @Min(0) int page) {
        return chatService.getChatHistory(deliveryId, userId, page);
    }

    @PostMapping("/{deliveryId}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessageResponse sendMessage(@PathVariable Long deliveryId,
                                           @RequestHeader("X-User-Id") Long userId,
                                           @Valid @RequestBody SendMessageRequest request) {
        return chatService.sendMessage(deliveryId, userId, request.text());
    }

    @PostMapping("/socket-ticket")
    public ResponseEntity<Map<String, String>> createSocketTicket(@RequestHeader("X-User-Id") Long userId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("ticket", socketTickets.issue(userId)));
    }

    @ExceptionHandler(ChatUnavailableException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public void handleUnavailableChat() {
        // Ответ одинаковый для отсутствующего и чужого чата.
    }

    public record SendMessageRequest(@NotBlank @Size(max = 255) String text) {
    }
}

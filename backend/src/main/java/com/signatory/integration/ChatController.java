package com.signatory.integration;

import com.signatory.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        return ApiResponse.ok(Map.of(
                "configured", chatService.isConfigured(),
                "model", chatService.activeModel()
        ));
    }

    @PostMapping("/ask")
    public ApiResponse<ChatService.ChatReply> ask(@Valid @RequestBody ChatAskRequest request) {
        return ApiResponse.ok(chatService.ask(request.message(), request.contractId(), request.history()));
    }

    public record ChatAskRequest(
            @NotBlank @Size(max = 2000) String message,
            UUID contractId,
            List<ChatService.ChatTurn> history
    ) {}
}

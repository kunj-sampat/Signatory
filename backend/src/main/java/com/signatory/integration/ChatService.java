package com.signatory.integration;

import java.util.List;
import java.util.UUID;

public interface ChatService {

    boolean isConfigured();

    String activeModel();

    ChatReply ask(String message, UUID contractId, List<ChatTurn> history);

    record ChatTurn(String role, String content) {}

    record ChatReply(
            boolean configured,
            String model,
            String reply,
            String statusNote
    ) {}
}

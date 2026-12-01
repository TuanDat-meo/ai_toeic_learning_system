package com.toeic.ai.toeic_api.chat;

import java.util.UUID;

public record AiChatResponse(String reply, UUID sessionId, String sessionTitle) {
    public AiChatResponse(String reply) {
        this(reply, null, null);
    }
}

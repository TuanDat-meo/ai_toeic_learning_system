package com.toeic.ai.toeic_api.chat;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public record AiChatRequest(
        UUID sessionId,
        @NotEmpty @Size(max = 30) List<@Valid AiChatTurn> messages) { }

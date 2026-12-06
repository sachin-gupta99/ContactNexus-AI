package com.sachingupta.contactnexus.ai.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of POST /api/v1/chat. The message is trimmed before it is validated. */
public record ChatMessageRequest(@NotBlank @Size(max = 4000) String message) {

    public ChatMessageRequest {
        message = message == null ? null : message.strip();
    }
}

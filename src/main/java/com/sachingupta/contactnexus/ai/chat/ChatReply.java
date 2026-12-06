package com.sachingupta.contactnexus.ai.chat;

/** Response of POST /api/v1/chat. Named to avoid Spring AI's ChatResponse. */
public record ChatReply(String reply) {
}

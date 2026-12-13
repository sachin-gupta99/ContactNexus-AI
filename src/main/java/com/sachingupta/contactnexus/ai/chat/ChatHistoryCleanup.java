package com.sachingupta.contactnexus.ai.chat;

import com.sachingupta.contactnexus.ai.events.ContactEvent;
import com.sachingupta.contactnexus.ai.events.ContactEventHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Deleting an account deletes its chat history too (the history holds contact details). */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatHistoryCleanup implements ContactEventHandler {

    private final ChatHistoryRepository history;

    @Override
    public void handle(ContactEvent event) {
        if (!"contact.owner_deleted".equals(event.eventType())) return;
        long ownerId = event.payload().path("ownerId").asLong();
        history.clear(ownerId);
        log.info("Cleared chat history for deleted owner {}", ownerId);
    }
}

package com.sachingupta.contactnexus.ai.chat;

import com.sachingupta.contactnexus.ai.events.ContactEvent;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class ChatHistoryCleanupTest {

    private final ChatHistoryRepository history = mock(ChatHistoryRepository.class);
    private final ChatHistoryCleanup cleanup = new ChatHistoryCleanup(history);

    private static ContactEvent event(String type, String payload) {
        return new ContactEvent(UUID.randomUUID(), type, "user", "7", Instant.now(),
                JsonMapper.builder().build().readTree(payload));
    }

    @Test
    void accountDeletionWipesThatUsersChat() {
        cleanup.handle(event("contact.owner_deleted", "{\"ownerId\":7}"));

        verify(history).clear(7);
    }

    @Test
    void otherEventsAreIgnored() {
        cleanup.handle(event("contact.deleted", "{\"contactId\":1,\"ownerId\":7}"));

        verifyNoInteractions(history);
    }
}

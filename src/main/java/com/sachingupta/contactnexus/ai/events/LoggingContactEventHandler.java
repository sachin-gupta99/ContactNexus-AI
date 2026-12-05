package com.sachingupta.contactnexus.ai.events;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Placeholder until the embedding / RAG pipeline exists: logs each event's
 * metadata (never the payload, which holds contact PII). Replace this class
 * with the real {@link ContactEventHandler}.
 */
@Slf4j
@Component
class LoggingContactEventHandler implements ContactEventHandler {

    @Override
    public void handle(ContactEvent event) {
        log.info("Received {} for {} {} (event {})",
                event.eventType(), event.aggregateType(), event.aggregateId(), event.eventId());
    }
}

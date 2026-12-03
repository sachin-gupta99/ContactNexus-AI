package com.sachingupta.contactnexus.ai.events;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

/**
 * A domain event from ContactNexus-Service, one row of its {@code outbox} table
 * as Debezium's outbox router publishes it to {@code contactnexus.events}.
 *
 * <pre>
 * {
 *   "eventId": "6f1c...",            outbox.id; deduplicate on it (at-least-once delivery)
 *   "eventType": "contact.updated",  outbox.type; also the routing key
 *   "aggregateType": "contact",      outbox.aggregate_type
 *   "aggregateId": "42",             outbox.aggregate_id
 *   "occurredAt": "2026-12-03T10:15:30.123456Z",
 *   "payload": { ... }               outbox.payload, the event body
 * }
 * </pre>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ContactEvent(
        UUID eventId,
        String eventType,
        String aggregateType,
        String aggregateId,
        Instant occurredAt,
        JsonNode payload) {

    /** An event without these can't be routed or deduplicated, so it is dead-lettered. */
    boolean isComplete() {
        return eventId != null && eventType != null && !eventType.isBlank()
                && aggregateId != null && payload != null;
    }
}

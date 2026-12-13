package com.sachingupta.contactnexus.ai.events;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class ContactEventListenerTest {

    /** What Debezium's outbox router publishes for one outbox row. */
    private static final String DEBEZIUM_BODY = """
            {
              "eventId": "6f1c2a4e-9d1b-4c6a-8f0e-2b7d5e3a1c90",
              "eventType": "contact.updated",
              "aggregateType": "contact",
              "aggregateId": "42",
              "occurredAt": "2026-12-03T10:15:30.123456Z",
              "payload": {"contactId": 42, "ownerId": 7, "changed": ["email"]}
            }""";

    private final ContactEventHandler handler = mock(ContactEventHandler.class);
    private final ContactEventHandler other = mock(ContactEventHandler.class);
    private final ContactEventListener listener = new ContactEventListener(java.util.List.of(handler, other));

    @Test
    void convertsADebeziumMessageWithoutContentType() {
        // Debezium sets no content-type, so Spring AMQP sees its default
        // application/octet-stream. The converter must still read it as JSON.
        MessageProperties props = new MessageProperties();
        props.setInferredArgumentType(ContactEvent.class);
        Message message = new Message(DEBEZIUM_BODY.getBytes(StandardCharsets.UTF_8), props);

        Object converted = new JacksonJsonMessageConverter().fromMessage(message);

        assertThat(converted).isInstanceOfSatisfying(ContactEvent.class, event -> {
            assertThat(event.eventId()).isEqualTo(UUID.fromString("6f1c2a4e-9d1b-4c6a-8f0e-2b7d5e3a1c90"));
            assertThat(event.eventType()).isEqualTo("contact.updated");
            assertThat(event.aggregateType()).isEqualTo("contact");
            assertThat(event.aggregateId()).isEqualTo("42");
            assertThat(event.occurredAt()).isEqualTo(Instant.parse("2026-12-03T10:15:30.123456Z"));
            assertThat(event.payload().get("ownerId").asInt()).isEqualTo(7);
        });
    }

    @Test
    void passesACompleteEventToTheHandler() {
        ContactEvent event = event(UUID.randomUUID(), "interaction.logged");

        listener.onEvent(event);

        verify(handler).handle(event);
        verify(other).handle(event);
    }

    @Test
    void deadLettersAnEventWithoutIdOrType() {
        assertThatThrownBy(() -> listener.onEvent(event(null, "contact.created")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThatThrownBy(() -> listener.onEvent(event(UUID.randomUUID(), " ")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        verifyNoInteractions(handler, other);
    }

    private static ContactEvent event(UUID id, String type) {
        var payload = new tools.jackson.databind.ObjectMapper().createObjectNode().put("contactId", 42);
        return new ContactEvent(id, type, "contact", "42", Instant.now(), payload);
    }
}

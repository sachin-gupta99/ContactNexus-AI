package com.sachingupta.contactnexus.ai.events;

import lombok.RequiredArgsConstructor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Consumes {@code ai.contact-changes}. The body is JSON without a content-type
 * header (Debezium sets none); the Jackson converter accepts that and maps it
 * onto {@link ContactEvent} from this method's signature.
 *
 * <p>Failures: a body that isn't JSON, or an incomplete event, is rejected
 * straight to the DLQ. A handler exception is retried (application.yml) and
 * then dead-lettered.
 */
@Component
@RequiredArgsConstructor
class ContactEventListener {

    /** Every handler sees every event; each must be idempotent, since a retry re-runs all of them. */
    private final List<ContactEventHandler> handlers;

    @RabbitListener(queues = "${app.messaging.contact-changes-queue}")
    void onEvent(ContactEvent event) {
        if (!event.isComplete()) {
            // Retrying can't fix a malformed event.
            throw new AmqpRejectAndDontRequeueException("Incomplete contact event: " + event.eventId());
        }
        for (ContactEventHandler handler : handlers) {
            handler.handle(event);
        }
    }
}

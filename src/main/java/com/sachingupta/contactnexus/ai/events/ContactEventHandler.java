package com.sachingupta.contactnexus.ai.events;

/**
 * What the AI service does with a contact event (re-embed the contact, refresh
 * its summary, ...). Delivery is at-least-once, so implementations must be
 * idempotent on {@link ContactEvent#eventId()}. Throwing makes the listener
 * retry, then dead-letter the message.
 */
public interface ContactEventHandler {

    void handle(ContactEvent event);
}

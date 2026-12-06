package com.sachingupta.contactnexus.ai.chat;

/** The model call failed or returned nothing (Groq rate limit, timeout, 5xx, ...). Temporary. */
public class ModelUnavailableException extends RuntimeException {

    public ModelUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}

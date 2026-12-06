package com.sachingupta.contactnexus.ai.auth;

/** ContactNexus-Service rejected the access token. The message never contains the token. */
public class InvalidTokenException extends RuntimeException {

    public InvalidTokenException(String message) {
        super(message);
    }
}

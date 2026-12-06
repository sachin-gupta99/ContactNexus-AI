package com.sachingupta.contactnexus.ai.auth;

/**
 * The token could not be checked: ContactNexus-Service was unreachable, timed out,
 * failed, rate-limited us, or answered without a user. Temporary, so not a reason
 * to sign the user out. The message never contains the token.
 */
public class AuthUnavailableException extends RuntimeException {

    public AuthUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}

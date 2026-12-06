package com.sachingupta.contactnexus.ai.auth;

/**
 * The ContactNexus user a request's access token belongs to, as confirmed by
 * ContactNexus-Service. The only trusted source of the user id: never take it
 * from the request body or from the model.
 */
public record VerifiedUser(long userId, String email, String name) {

    /** Request attribute TokenVerificationFilter stores the user under. */
    public static final String ATTRIBUTE = "contactnexus.verifiedUser";
}

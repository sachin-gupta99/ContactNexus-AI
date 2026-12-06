package com.sachingupta.contactnexus.ai.auth;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Asks ContactNexus-Service who an access token belongs to
 * ({@code GET /api/v1/auth/verify}). The Service holds the JWT secret; this service
 * never sees it.
 *
 * <p>401, 403 and other 4xx mean the token is not valid. 429, 5xx, timeouts,
 * connection errors and a 200 without a user mean it could not be checked.
 */
public class ContactNexusServiceClient {

    private final RestClient restClient;

    /** {@code builder} carries the HTTP client (timeouts); tests bind a mock server to it. */
    public ContactNexusServiceClient(RestClient.Builder builder, ServiceClientProperties props) {
        this.restClient = builder.baseUrl(props.baseUrl()).build();
    }

    public VerifiedUser verify(String token) {
        VerifyBody body;
        try {
            body = restClient.get()
                    .uri("/api/v1/auth/verify")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == 429 || response.getStatusCode().is5xxServerError()) {
                            throw new AuthUnavailableException("ContactNexus-Service answered " + status, null);
                        }
                        throw new InvalidTokenException("ContactNexus-Service rejected the token (" + status + ")");
                    })
                    .body(VerifyBody.class);
        } catch (ResourceAccessException e) {
            throw new AuthUnavailableException("ContactNexus-Service unreachable", e);
        } catch (RestClientException e) {
            throw new AuthUnavailableException("ContactNexus-Service returned an unreadable response", e);
        }
        if (body == null || body.userId() == null) {
            throw new AuthUnavailableException("ContactNexus-Service returned no user", null);
        }
        return new VerifiedUser(body.userId(), body.email(), body.name());
    }

    /** Nullable fields so a missing userId is detectable. */
    private record VerifyBody(Long userId, String email, String name) {
    }
}

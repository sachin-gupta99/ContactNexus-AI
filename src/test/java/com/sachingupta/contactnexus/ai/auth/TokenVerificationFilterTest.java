package com.sachingupta.contactnexus.ai.auth;

import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TokenVerificationFilterTest {

    private final TokenVerifier verifier = mock(TokenVerifier.class);
    private final TokenVerificationFilter filter = new TokenVerificationFilter(verifier);
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final MockFilterChain chain = new MockFilterChain();

    private static MockHttpServletRequest request(String uri, String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return request;
    }

    private void assertRejected(int status, String error) throws IOException {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString()).isEqualTo("{\"error\":\"" + error + "\"}");
        assertThat(chain.getRequest()).as("chain must not run").isNull();
    }

    @Test
    void noHeaderIs401MissingToken() throws ServletException, IOException {
        filter.doFilter(request("/api/v1/chat", null), response, chain);

        assertRejected(401, "missing_token");
        verifyNoInteractions(verifier);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Basic abc", "Bearer   ", "Bearer", "bearertoken"})
    void nonBearerOrBlankBearerIs401MissingToken(String header) throws ServletException, IOException {
        filter.doFilter(request("/api/v1/chat", header), response, chain);

        assertRejected(401, "missing_token");
        verifyNoInteractions(verifier);
    }

    @Test
    void invalidTokenIs401() throws ServletException, IOException {
        when(verifier.verify("bad")).thenThrow(new InvalidTokenException("rejected (401)"));

        filter.doFilter(request("/api/v1/chat", "Bearer bad"), response, chain);

        assertRejected(401, "invalid_token");
    }

    @Test
    void serviceDownIs503() throws ServletException, IOException {
        when(verifier.verify("tok")).thenThrow(new AuthUnavailableException("unreachable", null));

        filter.doFilter(request("/api/v1/chat", "Bearer tok"), response, chain);

        assertRejected(503, "auth_unavailable");
    }

    @Test
    void validTokenSetsAttributeAndContinues() throws ServletException, IOException {
        VerifiedUser user = new VerifiedUser(7, "x@y.z", "X");
        when(verifier.verify("good")).thenReturn(user);
        MockHttpServletRequest request = request("/api/v1/chat", "Bearer good");

        filter.doFilter(request, response, chain);

        assertThat(chain.getRequest()).isSameAs(request);
        assertThat(request.getAttribute(VerifiedUser.ATTRIBUTE)).isEqualTo(user);
        verify(verifier).verify("good");
    }

    /** Spring MVC decodes paths and drops ;params, so these still reach /api controllers. */
    @ParameterizedTest
    @ValueSource(strings = {"/%61pi/v1/chat", "/api;x=1/v1/chat", "//api/v1/chat", "/other"})
    void encodedOrUnusualPathsStillNeedAToken(String uri) throws ServletException, IOException {
        filter.doFilter(request(uri, null), response, chain);

        assertRejected(401, "missing_token");
    }

    @Test
    void actuatorIsNotFiltered() throws ServletException, IOException {
        filter.doFilter(request("/actuator/health", null), response, chain);

        assertThat(chain.getRequest()).isNotNull();
        verifyNoInteractions(verifier);
    }
}

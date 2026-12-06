package com.sachingupta.contactnexus.ai.auth;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class ContactNexusServiceClientTest {

    private static final String VERIFY_URL = "http://service.test/api/v1/auth/verify";

    private MockRestServiceServer server;
    private ContactNexusServiceClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new ContactNexusServiceClient(builder, new ServiceClientProperties(
                "http://service.test", Duration.ofSeconds(5), Duration.ofSeconds(60)));
    }

    @Test
    void okResponseBecomesVerifiedUser() {
        server.expect(requestTo(VERIFY_URL)).andExpect(method(GET))
                .andExpect(header("Authorization", "Bearer tok-1"))
                .andRespond(withSuccess("{\"userId\":42,\"email\":\"a@b.c\",\"name\":\"Ann\"}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.verify("tok-1")).isEqualTo(new VerifiedUser(42, "a@b.c", "Ann"));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 400})
    void clientErrorsAreInvalidToken(int status) {
        server.expect(requestTo(VERIFY_URL)).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThatThrownBy(() -> client.verify("tok")).isInstanceOf(InvalidTokenException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 503})
    void tooManyRequestsAndServerErrorsAreUnavailable(int status) {
        server.expect(requestTo(VERIFY_URL)).andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThatThrownBy(() -> client.verify("tok")).isInstanceOf(AuthUnavailableException.class);
    }

    @Test
    void okWithoutUserIdIsUnavailable() {
        server.expect(requestTo(VERIFY_URL))
                .andRespond(withSuccess("{\"email\":\"a@b.c\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.verify("tok")).isInstanceOf(AuthUnavailableException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 503})
    void exceptionMessagesNeverContainTheToken(int status) {
        server.expect(requestTo(VERIFY_URL)).andRespond(withStatus(HttpStatus.valueOf(status)));

        Throwable thrown = catchThrowable(() -> client.verify("secret-token-xyz"));

        assertThat(thrown).isNotNull();
        for (Throwable t = thrown; t != null; t = t.getCause()) {
            assertThat(String.valueOf(t.getMessage())).doesNotContain("secret-token-xyz");
        }
    }
}

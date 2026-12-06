package com.sachingupta.contactnexus.ai.auth;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TokenVerifierTest {

    private final ContactNexusServiceClient client = mock(ContactNexusServiceClient.class);
    private final TokenVerifier verifier = new TokenVerifier(client);

    private static final VerifiedUser ANN = new VerifiedUser(42, "a@b.c", "Ann");

    @Test
    void secondCallWithSameTokenIsCached() {
        when(client.verify("t")).thenReturn(ANN);

        assertThat(verifier.verify("t")).isEqualTo(ANN);
        assertThat(verifier.verify("t")).isEqualTo(ANN);
        verify(client, times(1)).verify("t");
    }

    @Test
    void differentTokensAreCheckedSeparately() {
        when(client.verify("t1")).thenReturn(ANN);
        when(client.verify("t2")).thenReturn(ANN);

        verifier.verify("t1");
        verifier.verify("t2");
        verify(client).verify("t1");
        verify(client).verify("t2");
    }

    @Test
    void failuresAreNotCached() {
        when(client.verify("t"))
                .thenThrow(new AuthUnavailableException("ContactNexus-Service unreachable", null))
                .thenReturn(ANN);

        assertThatThrownBy(() -> verifier.verify("t")).isInstanceOf(AuthUnavailableException.class);
        assertThat(verifier.verify("t")).isEqualTo(ANN);
        verify(client, times(2)).verify("t");
    }

    /**
     * A slow Service call (Render cold start) must not hold a cache lock: a second
     * request for the same key must not wait for the first one to finish.
     */
    @Test
    void aSlowCheckDoesNotBlockAnotherCheck() throws Exception {
        CountDownLatch firstCallStarted = new CountDownLatch(1);
        CountDownLatch releaseFirstCall = new CountDownLatch(1);
        when(client.verify("t")).thenAnswer(invocation -> {
            if (firstCallStarted.getCount() > 0) {
                firstCallStarted.countDown();
                releaseFirstCall.await(10, TimeUnit.SECONDS);
            }
            return ANN;
        });

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<VerifiedUser> slow = pool.submit(() -> verifier.verify("t"));
            assertThat(firstCallStarted.await(5, TimeUnit.SECONDS)).isTrue();

            Future<VerifiedUser> second = pool.submit(() -> verifier.verify("t"));
            assertThat(second.get(2, TimeUnit.SECONDS)).isEqualTo(ANN);

            releaseFirstCall.countDown();
            assertThat(slow.get(5, TimeUnit.SECONDS)).isEqualTo(ANN);
        } finally {
            releaseFirstCall.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void sha256HexIsStable() {
        assertThat(TokenVerifier.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }
}

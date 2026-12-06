package com.sachingupta.contactnexus.ai.auth;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Checks access tokens through ContactNexus-Service, caching each successful check
 * for 60 seconds so a conversation costs one call per minute, not one per message.
 * Trade-off: a deleted account keeps working for up to 60 seconds.
 *
 * <p>The cache key is the token's SHA-256, so tokens are never held as map keys.
 * Failures are not cached: the next request asks the Service again.
 */
@Component
public class TokenVerifier {

    private final ContactNexusServiceClient client;
    private final Cache<String, VerifiedUser> verified = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofSeconds(60))
            .maximumSize(10_000)
            .build();

    public TokenVerifier(ContactNexusServiceClient client) {
        this.client = client;
    }

    /**
     * @throws InvalidTokenException    the Service rejected the token
     * @throws AuthUnavailableException the token could not be checked right now
     */
    public VerifiedUser verify(String token) {
        String key = sha256Hex(token);
        VerifiedUser cached = verified.getIfPresent(key);
        if (cached != null) {
            return cached;
        }
        // Called outside the cache: Cache.get(key, loader) would hold a lock for the
        // whole call (up to 60 s on a cold start) and block other users' keys.
        VerifiedUser user = client.verify(token);
        verified.put(key, user);
        return user;
    }

    static String sha256Hex(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}

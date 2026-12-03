package io.quarkiverse.flow.oidc.cache;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * A token obtained from an OIDC client, as stored in a {@link TokenCacheRepository}.
 *
 * @param accessToken the access token sent downstream
 * @param expiresAt when the token expires, or {@code null} when the server didn't say ({@code expires_in} absent);
 *        such tokens are never cached
 * @param createdAt when the token was obtained
 */
public record CachedToken(String accessToken, Instant expiresAt, Instant createdAt) {

    public CachedToken {
        Objects.requireNonNull(accessToken, "'accessToken' must not be null");
        Objects.requireNonNull(createdAt, "'createdAt' must not be null");
    }

    /**
     * Whether the token can be cached: only tokens with a known expiry are.
     */
    public boolean hasExpiry() {
        return expiresAt != null;
    }

    /**
     * Whether the token expires within {@code window} of {@code now}. A token without a known expiry always does, so it
     * is never served from the cache.
     */
    public boolean expiresWithin(Duration window, Instant now) {
        return !hasExpiry() || !now.plus(window).isBefore(expiresAt);
    }

    /**
     * Doesn't print the access token.
     */
    @Override
    public String toString() {
        return "CachedToken[accessToken=***, expiresAt=" + expiresAt + ", createdAt=" + createdAt + "]";
    }
}
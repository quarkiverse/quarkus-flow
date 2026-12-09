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
 * @param refreshToken the refresh token returned with it, or {@code null}; when present, the entry is kept after the
 *        access token expires so it can be renewed
 * @param refreshExpiresAt when the refresh token expires, or {@code null} when the server didn't say
 */
public record CachedToken(String accessToken, Instant expiresAt, Instant createdAt, String refreshToken,
        Instant refreshExpiresAt) {

    public CachedToken {
        Objects.requireNonNull(accessToken, "'accessToken' must not be null");
        Objects.requireNonNull(createdAt, "'createdAt' must not be null");
    }

    /**
     * A token without a refresh token.
     */
    public CachedToken(String accessToken, Instant expiresAt, Instant createdAt) {
        this(accessToken, expiresAt, createdAt, null, null);
    }

    /**
     * Whether the token can be cached: only tokens with a known expiry are.
     */
    public boolean hasExpiry() {
        return expiresAt != null;
    }

    /**
     * Whether a refresh token came with it.
     */
    public boolean renewable() {
        return refreshToken != null;
    }

    /**
     * Whether the token expires within {@code window} of {@code now}. A token without a known expiry always does, so it
     * is never served from the cache.
     */
    public boolean expiresWithin(Duration window, Instant now) {
        return !hasExpiry() || !now.plus(window).isBefore(expiresAt);
    }

    /**
     * Until when the entry is worth keeping: the refresh token's expiry for a renewable token (or {@code null}, meaning
     * no known end, when the server didn't say), otherwise the access token's.
     */
    public Instant keepUntil() {
        return renewable() ? refreshExpiresAt : expiresAt;
    }

    /**
     * Whether the entry is no longer worth keeping within {@code window} of {@code now}: the access token, or for a
     * renewable token the refresh token, expires by then. A renewable token whose refresh token has no known expiry is
     * kept.
     */
    public boolean uselessWithin(Duration window, Instant now) {
        if (!renewable()) {
            return expiresWithin(window, now);
        }
        return refreshExpiresAt != null && !now.plus(window).isBefore(refreshExpiresAt);
    }

    /**
     * Doesn't print the tokens.
     */
    @Override
    public String toString() {
        return "CachedToken[accessToken=***, expiresAt=" + expiresAt + ", createdAt=" + createdAt
                + ", refreshToken=" + (renewable() ? "***" : "none") + ", refreshExpiresAt=" + refreshExpiresAt + "]";
    }
}

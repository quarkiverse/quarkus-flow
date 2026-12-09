package io.quarkiverse.flow.oidc.cache;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Stores tokens obtained from OIDC clients and links them to the workflow instances that use them.
 * <p>
 * The default implementation, {@link CaffeineTokenCacheRepository}, keeps everything in memory. Provide another bean of
 * this type to replace it.
 * <p>
 * Implementations must be thread-safe.
 */
public interface TokenCacheRepository {

    /**
     * Returns the cached token for {@code key}, or obtains one with {@code acquirer}, and links {@code instanceId} to
     * it.
     * <p>
     * A token that expires within the refresh window counts as missing. Concurrent calls for the same key while a token
     * is being obtained share that one acquisition. A failed acquisition is not cached: every caller waiting on it gets
     * the failure, and the next call tries again. A token without a known expiry ({@link CachedToken#hasExpiry()} is
     * {@code false}) is returned but not stored. A renewable token ({@link CachedToken#renewable()}) is kept until its
     * refresh token expires, so the acquirer can renew it.
     *
     * @param key the cache key
     * @param instanceId the workflow instance using the token, or {@code null} to cache without linking
     * @param acquirer obtains a new token, given the token it replaces (one that entered the refresh window, or
     *        {@code null}); called at most once per acquisition
     * @return the token
     */
    CompletableFuture<CachedToken> getOrAcquire(TokenCacheKey key, String instanceId,
            Function<CachedToken, CompletableFuture<CachedToken>> acquirer);

    /**
     * Same as {@link #getOrAcquire(TokenCacheKey, String, Function)}, for an acquirer that doesn't renew tokens.
     */
    default CompletableFuture<CachedToken> getOrAcquire(TokenCacheKey key, String instanceId,
            Supplier<CompletableFuture<CachedToken>> acquirer) {
        return getOrAcquire(key, instanceId, previous -> acquirer.get());
    }

    /**
     * Removes the links of a terminated instance and evicts the tokens no other instance is linked to.
     *
     * @param instanceId the terminated workflow instance
     * @return how many tokens were evicted
     */
    int unlinkInstance(String instanceId);

    /**
     * Evicts the tokens that expire within {@code window}; for a renewable token, when its refresh token does.
     *
     * @param window the refresh window
     * @return how many tokens were evicted
     */
    int evictNearingExpiry(Duration window);

    /**
     * Evicts the token for {@code key}, if any.
     *
     * @param key the cache key
     */
    void evict(TokenCacheKey key);

    /**
     * @return how many tokens are stored
     */
    int size();
}

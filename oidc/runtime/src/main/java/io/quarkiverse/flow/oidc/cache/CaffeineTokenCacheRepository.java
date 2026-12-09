package io.quarkiverse.flow.oidc.cache;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Reserve;
import jakarta.inject.Inject;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkus.cache.Cache;
import io.quarkus.cache.CacheManager;
import io.quarkus.cache.CaffeineCache;

/**
 * Default {@link TokenCacheRepository}: tokens live in the {@code quarkus-cache} Caffeine cache {@value #CACHE_NAME}
 * and are lost on restart.
 * <p>
 * The cache stores only obtained tokens, each expiring on its own {@code expires_in}, or for a renewable token when its
 * refresh token expires, so the acquirer can renew it. Coordination per key lives
 * beside it: the acquisition in progress, which every caller for that key waits on (single flight), and the instances
 * linked to the key. Every change for a key happens inside {@link ConcurrentHashMap#compute} on that key, so lookups,
 * renewals and evictions of one key never interleave. The acquirer runs outside that lock, so no token request blocks
 * other callers.
 * <p>
 * Links don't live in the cache, so a token the cache expires on its own keeps the instances that used it: the
 * renewed token is linked to them too.
 * <p>
 * When the Caffeine backend is unavailable ({@code quarkus.cache.enabled=false} or another backend), tokens are not
 * stored: concurrent callers still share one acquisition, but each new call requests a token.
 */
@ApplicationScoped
@Reserve
@Priority(0)
public class CaffeineTokenCacheRepository implements TokenCacheRepository {

    /**
     * Name of the {@code quarkus-cache} cache holding the tokens, configurable under
     * {@code quarkus.cache.caffeine."quarkus-flow-oidc-tokens".*}.
     */
    public static final String CACHE_NAME = "quarkus-flow-oidc-tokens";

    private static final Logger LOG = LoggerFactory.getLogger(CaffeineTokenCacheRepository.class);

    /**
     * {@code null} when the Caffeine backend is unavailable: nothing is stored.
     */
    private final CaffeineCache tokens;
    private final Map<TokenCacheKey, KeyState> states = new ConcurrentHashMap<>();
    private final Map<String, Set<TokenCacheKey>> instanceLinks = new ConcurrentHashMap<>();
    private final Duration refreshWindow;
    private final Clock clock;
    private volatile boolean perItemExpirationWarned;

    @Inject
    public CaffeineTokenCacheRepository(FlowOidcConfig config, CacheManager cacheManager) {
        this(config.tokenCache().refreshWindow(), Clock.systemUTC(), cacheManager.getCache(CACHE_NAME)
                .orElseThrow(() -> new IllegalStateException("The OIDC token cache '" + CACHE_NAME
                        + "' is not registered in quarkus-cache")));
    }

    CaffeineTokenCacheRepository(Duration refreshWindow, Clock clock, Cache cache) {
        this.refreshWindow = refreshWindow;
        this.clock = clock;
        this.tokens = caffeine(cache);
    }

    @Override
    public CompletableFuture<CachedToken> getOrAcquire(TokenCacheKey key, String instanceId,
            Function<CachedToken, CompletableFuture<CachedToken>> acquirer) {
        CompletableFuture<CachedToken> created = new CompletableFuture<>();
        AtomicReference<CompletableFuture<CachedToken>> result = new AtomicReference<>();
        AtomicReference<CachedToken> replaced = new AtomicReference<>();
        states.compute(key, (k, current) -> {
            KeyState state = current != null ? current : new KeyState();
            if (instanceId != null) {
                // Both sides of the link change together, and the instance's side inside its own compute, so
                // unlinkInstance either finds the key or runs before the link exists: never in between
                state.instances.add(instanceId);
                instanceLinks.compute(instanceId, (id, keys) -> {
                    Set<TokenCacheKey> linked = keys != null ? keys : new HashSet<>();
                    linked.add(key);
                    return linked;
                });
            }
            if (state.pending != null) {
                result.set(state.pending);
            } else {
                CachedToken cached = storedToken(key);
                if (cached != null && !cached.expiresWithin(refreshWindow, clock.instant())) {
                    result.set(CompletableFuture.completedFuture(cached));
                } else {
                    // Only this caller acquires; the others find the pending acquisition. The token it replaces stays
                    // stored until then, so a renewable one is still there if the renewal fails
                    replaced.set(cached);
                    state.pending = created;
                    result.set(created);
                }
            }
            return state.idle() ? null : state;
        });
        if (result.get() == created) {
            acquire(key, created, () -> acquirer.apply(replaced.get()));
        }
        return result.get();
    }

    @Override
    public int unlinkInstance(String instanceId) {
        Set<TokenCacheKey> keys = instanceLinks.remove(instanceId);
        if (keys == null) {
            return 0;
        }
        AtomicInteger evicted = new AtomicInteger();
        for (TokenCacheKey key : keys) {
            states.computeIfPresent(key, (k, state) -> {
                state.instances.remove(instanceId);
                // A pending acquisition goes too: its callers hold its future and still get the token, but it finds the
                // state gone when it completes and stores nothing, so the token doesn't outlive its last instance
                if (state.instances.isEmpty()) {
                    if (removeToken(key)) {
                        evicted.incrementAndGet();
                    }
                    return null;
                }
                return state;
            });
        }
        return evicted.get();
    }

    @Override
    public int evictNearingExpiry(Duration window) {
        AtomicInteger evicted = new AtomicInteger();
        for (Object stored : storedKeys()) {
            TokenCacheKey key = (TokenCacheKey) stored;
            states.compute(key, (k, state) -> {
                CachedToken token = storedToken(key);
                if (token != null && token.uselessWithin(window, clock.instant())) {
                    invalidate(key);
                    evicted.incrementAndGet();
                }
                return state;
            });
        }
        return evicted.get();
    }

    @Override
    public void evict(TokenCacheKey key) {
        states.compute(key, (k, state) -> {
            invalidate(key);
            return state;
        });
    }

    @Override
    public int size() {
        return storedKeys().size();
    }

    private void acquire(TokenCacheKey key, CompletableFuture<CachedToken> created,
            Supplier<CompletableFuture<CachedToken>> acquirer) {
        CompletableFuture<CachedToken> acquisition;
        try {
            acquisition = acquirer.get();
        } catch (RuntimeException e) {
            acquisition = CompletableFuture.failedFuture(e);
        }
        acquisition.whenComplete((token, error) -> {
            Throwable failure = error != null ? error
                    : token == null ? new IllegalStateException("Token acquisition for " + key + " returned no token")
                            : null;
            try {
                // Settle the key before completing, so a caller retrying on failure doesn't find the acquisition again
                states.computeIfPresent(key, (k, state) -> {
                    if (state.pending != created) {
                        return state;
                    }
                    state.pending = null;
                    if (failure == null) {
                        store(key, token);
                    }
                    return state.idle() ? null : state;
                });
            } finally {
                // Waiters always get the outcome, even if storing failed
                if (failure != null) {
                    created.completeExceptionally(failure);
                } else {
                    created.complete(token);
                }
            }
        });
    }

    /**
     * Stores {@code token} until it is no longer useful ({@link CachedToken#keepUntil()}), replacing the token it renews.
     * Tokens without a known expiry, or already useless, are not stored, and the token they replace is dropped. A
     * renewable token whose refresh token has no known expiry is stored without a time to live: unlinking its instances
     * evicts it.
     */
    private void store(TokenCacheKey key, CachedToken token) {
        if (tokens == null) {
            return;
        }
        Instant keepUntil = token.keepUntil();
        Duration timeToLive = keepUntil == null ? null : Duration.between(clock.instant(), keepUntil);
        if (!token.hasExpiry() || (timeToLive != null && !timeToLive.isPositive())) {
            invalidate(key);
            return;
        }
        try {
            if (timeToLive == null) {
                tokens.put(key, CompletableFuture.completedFuture(token));
                return;
            }
            tokens.put(key, CompletableFuture.completedFuture(token), timeToLive);
        } catch (UnsupportedOperationException e) {
            // per-item-expiration turned off: the refresh window and the monitor still evict the token
            if (!perItemExpirationWarned) {
                perItemExpirationWarned = true;
                LOG.warn("Per-item expiration is off for the cache '{}': OIDC tokens leave it only through the refresh "
                        + "window. Remove 'quarkus.cache.caffeine.\"{}\".per-item-expiration=false'", CACHE_NAME,
                        CACHE_NAME);
            }
            tokens.put(key, CompletableFuture.completedFuture(token));
        }
    }

    private boolean removeToken(TokenCacheKey key) {
        if (storedToken(key) == null) {
            return false;
        }
        invalidate(key);
        return true;
    }

    /**
     * The cache holds only completed futures, so the token is available without waiting.
     */
    private CachedToken storedToken(TokenCacheKey key) {
        CompletableFuture<CachedToken> stored = tokens == null ? null : tokens.getIfPresent(key);
        return stored == null ? null : stored.getNow(null);
    }

    private Set<Object> storedKeys() {
        return tokens == null ? Set.of() : tokens.keySet();
    }

    /**
     * The Caffeine cache invalidates on subscription, on the calling thread, so this doesn't block.
     */
    private void invalidate(TokenCacheKey key) {
        if (tokens != null) {
            tokens.invalidate(key).subscribeAsCompletionStage().join();
        }
    }

    private static CaffeineCache caffeine(Cache cache) {
        try {
            return cache.as(CaffeineCache.class);
        } catch (IllegalStateException e) {
            LOG.warn("OIDC tokens are not cached: the cache '{}' doesn't use the Caffeine backend of quarkus-cache, "
                    + "which is disabled or replaced", CACHE_NAME);
            return null;
        }
    }

    /**
     * Coordination for one key. Only read and changed inside {@code states.compute} for that key.
     */
    private static final class KeyState {

        private final Set<String> instances = new HashSet<>();
        private CompletableFuture<CachedToken> pending;

        private boolean idle() {
            return instances.isEmpty() && pending == null;
        }
    }
}

package io.quarkiverse.flow.oidc.cache;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkus.arc.DefaultBean;

/**
 * Default {@link TokenCacheRepository}: tokens live in memory and are lost on restart.
 * <p>
 * Each key holds one future. While it is pending, every caller for that key waits on it; once it holds a token, the
 * token is served until it enters the refresh window. The acquirer runs outside the map's lock, so no token request
 * happens while other keys are blocked.
 */
@ApplicationScoped
@DefaultBean
public class InMemoryTokenCacheRepository implements TokenCacheRepository {

    private final Map<TokenCacheKey, Entry> entries = new ConcurrentHashMap<>();
    private final Map<String, Set<TokenCacheKey>> instanceLinks = new ConcurrentHashMap<>();
    private final Duration refreshWindow;
    private final Clock clock;

    @Inject
    public InMemoryTokenCacheRepository(FlowOidcConfig config) {
        this(config.tokenCache().refreshWindow(), Clock.systemUTC());
    }

    InMemoryTokenCacheRepository(Duration refreshWindow, Clock clock) {
        this.refreshWindow = refreshWindow;
        this.clock = clock;
    }

    @Override
    public CompletableFuture<CachedToken> getOrAcquire(TokenCacheKey key, String instanceId,
            Supplier<CompletableFuture<CachedToken>> acquirer) {
        CompletableFuture<CachedToken> created = new CompletableFuture<>();
        Entry entry = entries.compute(key, (k, current) -> {
            Entry chosen = current != null && servable(current) ? current
                    // A replaced entry keeps its links: the same instances use the new token
                    : new Entry(created, current == null ? ConcurrentHashMap.newKeySet() : current.instances);
            if (instanceId != null) {
                chosen.instances.add(instanceId);
            }
            return chosen;
        });
        if (instanceId != null) {
            instanceLinks.computeIfAbsent(instanceId, id -> ConcurrentHashMap.newKeySet()).add(key);
        }
        if (entry.future == created) {
            acquire(key, entry, acquirer);
        }
        return entry.future;
    }

    @Override
    public int unlinkInstance(String instanceId) {
        Set<TokenCacheKey> keys = instanceLinks.remove(instanceId);
        if (keys == null) {
            return 0;
        }
        AtomicInteger evicted = new AtomicInteger();
        for (TokenCacheKey key : keys) {
            entries.computeIfPresent(key, (k, entry) -> {
                entry.instances.remove(instanceId);
                // A pending acquisition stays: its callers are waiting on it
                if (entry.instances.isEmpty() && entry.future.isDone()) {
                    evicted.incrementAndGet();
                    return null;
                }
                return entry;
            });
        }
        return evicted.get();
    }

    @Override
    public int evictNearingExpiry(Duration window) {
        AtomicInteger evicted = new AtomicInteger();
        for (TokenCacheKey key : entries.keySet()) {
            entries.computeIfPresent(key, (k, entry) -> {
                CachedToken token = completedToken(entry);
                if (token != null && token.expiresWithin(window, clock.instant())) {
                    evicted.incrementAndGet();
                    return null;
                }
                return entry;
            });
        }
        return evicted.get();
    }

    @Override
    public void evict(TokenCacheKey key) {
        entries.remove(key);
    }

    @Override
    public int size() {
        return (int) entries.values().stream().filter(entry -> completedToken(entry) != null).count();
    }

    private void acquire(TokenCacheKey key, Entry entry, Supplier<CompletableFuture<CachedToken>> acquirer) {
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
            // Drop the entry before completing it, so a caller retrying on failure doesn't find it again
            if (failure != null || !token.hasExpiry()) {
                entries.remove(key, entry);
            }
            if (failure != null) {
                entry.future.completeExceptionally(failure);
            } else {
                entry.future.complete(token);
            }
        });
    }

    private boolean servable(Entry entry) {
        if (!entry.future.isDone()) {
            return true;
        }
        CachedToken token = completedToken(entry);
        return token != null && !token.expiresWithin(refreshWindow, clock.instant());
    }

    private static CachedToken completedToken(Entry entry) {
        return entry.future.isDone() && !entry.future.isCompletedExceptionally() ? entry.future.getNow(null) : null;
    }

    private record Entry(CompletableFuture<CachedToken> future, Set<String> instances) {
    }
}

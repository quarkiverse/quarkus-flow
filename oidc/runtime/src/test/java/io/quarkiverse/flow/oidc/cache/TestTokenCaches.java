package io.quarkiverse.flow.oidc.cache;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import io.quarkus.cache.Cache;
import io.quarkus.cache.CacheManager;
import io.quarkus.cache.runtime.caffeine.CaffeineCacheImpl;
import io.quarkus.cache.runtime.caffeine.CaffeineCacheInfo;

/**
 * Builds the token cache as {@code quarkus-cache} would, for tests that don't start Quarkus.
 */
public final class TestTokenCaches {

    private TestTokenCaches() {
    }

    /**
     * A Caffeine cache configured like the one the extension registers, with per-item expiration.
     */
    public static Cache caffeine() {
        CaffeineCacheInfo info = new CaffeineCacheInfo();
        info.name = CaffeineTokenCacheRepository.CACHE_NAME;
        info.perItemExpiration = true;
        return new CaffeineCacheImpl(info, false);
    }

    /**
     * A {@link CacheManager} holding a {@link #caffeine()} cache under the token cache name.
     */
    public static CacheManager manager() {
        CacheManager manager = mock(CacheManager.class);
        when(manager.getCache(CaffeineTokenCacheRepository.CACHE_NAME)).thenReturn(Optional.of(caffeine()));
        return manager;
    }
}

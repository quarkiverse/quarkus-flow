package io.quarkiverse.flow.oidc.cache;

import java.time.Duration;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics.EvictionReason;
import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import io.vertx.core.Vertx;

/**
 * Evicts, every {@code quarkus.flow.oidc.token-cache.monitor-interval}, the cached tokens that entered the refresh
 * window, so they don't stay in memory. Lookups already treat those tokens as missing, so the next task obtains a new
 * one; the monitor doesn't renew tokens itself.
 * <p>
 * Eviction runs on a worker thread: a {@link TokenCacheRepository} other than the in-memory one may block.
 */
@ApplicationScoped
public class TokenCacheMonitor {

    private static final Logger LOG = LoggerFactory.getLogger(TokenCacheMonitor.class);

    private final FlowOidcConfig config;
    private final TokenCacheRepository tokenCache;
    private final FlowOidcMetrics metrics;
    private final Vertx vertx;

    private volatile Long timerId;

    @Inject
    public TokenCacheMonitor(FlowOidcConfig config, TokenCacheRepository tokenCache, Instance<FlowOidcMetrics> metrics,
            Vertx vertx) {
        this(config, tokenCache, FlowOidcMetrics.select(metrics), vertx);
    }

    public TokenCacheMonitor(FlowOidcConfig config, TokenCacheRepository tokenCache, FlowOidcMetrics metrics,
            Vertx vertx) {
        this.config = config;
        this.tokenCache = tokenCache;
        this.metrics = metrics;
        this.vertx = vertx;
    }

    void onStart(@Observes StartupEvent event) {
        start();
    }

    void onStop(@Observes ShutdownEvent event) {
        stop();
    }

    void start() {
        Duration interval = config.tokenCache().monitorInterval();
        if (!config.enabled() || !config.tokenCache().enabled() || interval.isZero() || interval.isNegative()) {
            LOG.debug("Flow OIDC: token cache monitor not started");
            return;
        }
        timerId = vertx.setPeriodic(interval.toMillis(), id -> vertx.executeBlocking(this::evictNearingExpiry, false));
    }

    void stop() {
        Long id = timerId;
        if (id != null) {
            vertx.cancelTimer(id);
            timerId = null;
        }
    }

    int evictNearingExpiry() {
        int evicted = tokenCache.evictNearingExpiry(config.tokenCache().refreshWindow());
        metrics.tokensEvicted(EvictionReason.NEAR_EXPIRY, evicted);
        if (evicted > 0) {
            LOG.debug("Flow OIDC: evicted {} cached token(s) nearing expiry", evicted);
        }
        return evicted;
    }
}

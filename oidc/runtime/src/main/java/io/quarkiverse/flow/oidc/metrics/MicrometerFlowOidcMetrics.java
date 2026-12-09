package io.quarkiverse.flow.oidc.metrics;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkiverse.flow.config.FlowMetricsConfig;
import io.quarkiverse.flow.oidc.cache.TokenCacheRepository;
import io.quarkus.arc.lookup.LookupUnlessProperty;

/**
 * Records the Flow OIDC token metrics with Micrometer, under the same prefix as the other Quarkus Flow metrics
 * ({@code quarkus.flow.metrics.prefix}, default {@code quarkus.flow}). Registered only when Micrometer is present, and
 * hidden from lookups when {@code quarkus.flow.metrics.enabled=false}, like the core metrics listener: obtain it with
 * {@link FlowOidcMetrics#select}.
 */
@ApplicationScoped
@LookupUnlessProperty(name = "quarkus.flow.metrics.enabled", stringValue = "false", lookupIfMissing = true)
public class MicrometerFlowOidcMetrics implements FlowOidcMetrics {

    static final String TOKEN_REQUESTS = "oidc.token.requests.total";
    static final String CACHE_LOOKUPS = "oidc.token.cache.lookups.total";
    static final String EVICTIONS = "oidc.token.evictions.total";
    static final String CACHE_SIZE = "oidc.token.cache.size";
    static final String PROPAGATIONS = "oidc.token.propagations.total";

    private final MeterRegistry registry;
    private final String prefix;

    @Inject
    public MicrometerFlowOidcMetrics(MeterRegistry registry, FlowMetricsConfig flowMetricsConfig,
            TokenCacheRepository tokenCache) {
        this.registry = registry;
        this.prefix = flowMetricsConfig.prefix().orElse(FlowMetricsConfig.DEFAULT_PREFIX);
        Gauge.builder(name(CACHE_SIZE), tokenCache, TokenCacheRepository::size)
                .description("Tokens held by the Flow OIDC token cache")
                .register(registry);
    }

    @Override
    public void tokenRequested(String grant, boolean success) {
        Counter.builder(name(TOKEN_REQUESTS))
                .description("Tokens requested from OIDC clients")
                .tag("grant", grant == null ? "unknown" : grant)
                .tag("outcome", success ? "success" : "failure")
                .register(registry)
                .increment();
    }

    @Override
    public void cacheLookup(boolean hit) {
        Counter.builder(name(CACHE_LOOKUPS))
                .description("Lookups in the Flow OIDC token cache")
                .tag("result", hit ? "hit" : "miss")
                .register(registry)
                .increment();
    }

    @Override
    public void tokensEvicted(EvictionReason reason, int count) {
        if (count <= 0) {
            return;
        }
        Counter.builder(name(EVICTIONS))
                .description("Tokens evicted from the Flow OIDC token cache")
                .tag("reason", reason.tag())
                .register(registry)
                .increment(count);
    }

    @Override
    public void tokenPropagated(boolean forwarded) {
        Counter.builder(name(PROPAGATIONS))
                .description("Subject tokens forwarded unchanged to downstream services")
                .tag("outcome", forwarded ? "forwarded" : "missing")
                .register(registry)
                .increment();
    }

    private String name(String metric) {
        return prefix + "." + metric;
    }
}
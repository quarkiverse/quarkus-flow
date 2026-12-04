package io.quarkiverse.flow.oidc.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkiverse.flow.config.FlowMetricsConfig;
import io.quarkiverse.flow.oidc.cache.TokenCacheRepository;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics.EvictionReason;

class MicrometerFlowOidcMetricsTest {

    private SimpleMeterRegistry registry;
    private TokenCacheRepository tokenCache;
    private MicrometerFlowOidcMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        tokenCache = mock(TokenCacheRepository.class);
        FlowMetricsConfig config = mock(FlowMetricsConfig.class);
        when(config.prefix()).thenReturn(Optional.of("quarkus.flow"));
        metrics = new MicrometerFlowOidcMetrics(registry, config, tokenCache);
    }

    @Test
    @DisplayName("token_requests_are_counted_by_grant_and_outcome")
    void token_requests_are_counted_by_grant_and_outcome() {
        metrics.tokenRequested("client_credentials", true);
        metrics.tokenRequested("client_credentials", true);
        metrics.tokenRequested("client_credentials", false);

        assertThat(count("quarkus.flow.oidc.token.requests.total", "grant", "client_credentials", "outcome", "success"))
                .isEqualTo(2);
        assertThat(count("quarkus.flow.oidc.token.requests.total", "grant", "client_credentials", "outcome", "failure"))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("cache_lookups_are_counted_as_hit_or_miss")
    void cache_lookups_are_counted_as_hit_or_miss() {
        metrics.cacheLookup(true);
        metrics.cacheLookup(false);
        metrics.cacheLookup(true);

        assertThat(count("quarkus.flow.oidc.token.cache.lookups.total", "result", "hit")).isEqualTo(2);
        assertThat(count("quarkus.flow.oidc.token.cache.lookups.total", "result", "miss")).isEqualTo(1);
    }

    @Test
    @DisplayName("evictions_are_counted_by_reason_and_zero_is_not_recorded")
    void evictions_are_counted_by_reason_and_zero_is_not_recorded() {
        metrics.tokensEvicted(EvictionReason.ORPHAN, 3);
        metrics.tokensEvicted(EvictionReason.NEAR_EXPIRY, 0);

        assertThat(count("quarkus.flow.oidc.token.evictions.total", "reason", "orphan")).isEqualTo(3);
        assertThat(registry.find("quarkus.flow.oidc.token.evictions.total").tag("reason", "near-expiry").counter())
                .isNull();
    }

    @Test
    @DisplayName("propagations_are_counted_as_forwarded_or_missing")
    void propagations_are_counted_as_forwarded_or_missing() {
        metrics.tokenPropagated(true);
        metrics.tokenPropagated(false);

        assertThat(count("quarkus.flow.oidc.token.propagations.total", "outcome", "forwarded")).isEqualTo(1);
        assertThat(count("quarkus.flow.oidc.token.propagations.total", "outcome", "missing")).isEqualTo(1);
    }

    @Test
    @DisplayName("cache_size_gauge_reads_the_repository")
    void cache_size_gauge_reads_the_repository() {
        when(tokenCache.size()).thenReturn(4);

        assertThat(registry.get("quarkus.flow.oidc.token.cache.size").gauge().value()).isEqualTo(4);
    }

    @Test
    @DisplayName("metrics_use_the_configured_prefix")
    void metrics_use_the_configured_prefix() {
        FlowMetricsConfig config = mock(FlowMetricsConfig.class);
        when(config.prefix()).thenReturn(Optional.of("acme"));
        SimpleMeterRegistry other = new SimpleMeterRegistry();

        new MicrometerFlowOidcMetrics(other, config, tokenCache).cacheLookup(true);

        assertThat(other.find("acme.oidc.token.cache.lookups.total").counter()).isNotNull();
    }

    private double count(String name, String... tags) {
        return registry.get(name).tags(tags).counter().count();
    }
}
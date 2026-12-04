package io.quarkiverse.flow.oidc.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import io.quarkiverse.flow.oidc.FlowOidcConfig;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics.EvictionReason;
import io.vertx.core.Handler;
import io.vertx.core.Vertx;

class TokenCacheMonitorTest {

    private FlowOidcConfig config;
    private TokenCacheRepository tokenCache;
    private FlowOidcMetrics metrics;
    private Vertx vertx;
    private TokenCacheMonitor monitor;

    @BeforeEach
    void setUp() {
        config = mock(FlowOidcConfig.class, RETURNS_DEEP_STUBS);
        when(config.enabled()).thenReturn(true);
        when(config.tokenCache().enabled()).thenReturn(true);
        when(config.tokenCache().monitorInterval()).thenReturn(Duration.ofSeconds(60));
        when(config.tokenCache().refreshWindow()).thenReturn(Duration.ofSeconds(30));
        tokenCache = mock(TokenCacheRepository.class);
        metrics = mock(FlowOidcMetrics.class);
        vertx = mock(Vertx.class);
        when(vertx.setPeriodic(anyLong(), any())).thenReturn(7L);
        monitor = new TokenCacheMonitor(config, tokenCache, metrics, vertx);
    }

    @Test
    @DisplayName("monitor_schedules_eviction_at_the_configured_interval_and_cancels_it_on_stop")
    void monitor_schedules_eviction_at_the_configured_interval_and_cancels_it_on_stop() {
        monitor.start();
        verify(vertx).setPeriodic(eq(60_000L), any());

        monitor.stop();
        verify(vertx).cancelTimer(7L);
    }

    @Test
    @DisplayName("each_tick_evicts_on_a_worker_thread")
    @SuppressWarnings("unchecked")
    void each_tick_evicts_on_a_worker_thread() throws Exception {
        monitor.start();
        ArgumentCaptor<Handler<Long>> tick = ArgumentCaptor.forClass(Handler.class);
        verify(vertx).setPeriodic(eq(60_000L), tick.capture());

        tick.getValue().handle(7L);

        ArgumentCaptor<Callable<Integer>> work = ArgumentCaptor.forClass(Callable.class);
        verify(vertx).executeBlocking(work.capture(), eq(false));
        when(tokenCache.evictNearingExpiry(Duration.ofSeconds(30))).thenReturn(2);
        assertThat(work.getValue().call()).isEqualTo(2);
        verify(metrics).tokensEvicted(EvictionReason.NEAR_EXPIRY, 2);
    }

    @Test
    @DisplayName("monitor_does_not_start_when_the_interval_is_zero")
    void monitor_does_not_start_when_the_interval_is_zero() {
        when(config.tokenCache().monitorInterval()).thenReturn(Duration.ZERO);

        monitor.start();

        verify(vertx, never()).setPeriodic(anyLong(), any());
    }

    @Test
    @DisplayName("monitor_does_not_start_when_the_cache_or_flow_oidc_is_disabled")
    void monitor_does_not_start_when_the_cache_or_flow_oidc_is_disabled() {
        when(config.tokenCache().enabled()).thenReturn(false);
        monitor.start();

        when(config.tokenCache().enabled()).thenReturn(true);
        when(config.enabled()).thenReturn(false);
        monitor.start();

        verify(vertx, never()).setPeriodic(anyLong(), any());
    }

    @Test
    @DisplayName("stop_without_start_does_nothing")
    void stop_without_start_does_nothing() {
        monitor.stop();

        verify(vertx, never()).cancelTimer(anyLong());
    }
}
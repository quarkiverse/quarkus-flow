package io.quarkiverse.flow.oidc.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.enterprise.inject.Instance;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FlowOidcMetricsTest {

    @Test
    @DisplayName("select_returns_the_metrics_bean_that_can_be_looked_up")
    @SuppressWarnings("unchecked")
    void select_returns_the_metrics_bean_that_can_be_looked_up() {
        FlowOidcMetrics bean = mock(FlowOidcMetrics.class);
        Instance<FlowOidcMetrics> candidates = mock(Instance.class);
        when(candidates.isResolvable()).thenReturn(true);
        when(candidates.get()).thenReturn(bean);

        assertThat(FlowOidcMetrics.select(candidates)).isSameAs(bean);
    }

    @Test
    @DisplayName("select_records_nothing_when_no_metrics_bean_can_be_looked_up")
    @SuppressWarnings("unchecked")
    void select_records_nothing_when_no_metrics_bean_can_be_looked_up() {
        // Micrometer is absent, or quarkus.flow.metrics.enabled=false hides its bean
        Instance<FlowOidcMetrics> candidates = mock(Instance.class);
        when(candidates.isResolvable()).thenReturn(false);

        assertThat(FlowOidcMetrics.select(candidates)).isSameAs(NoopFlowOidcMetrics.INSTANCE);
    }
}

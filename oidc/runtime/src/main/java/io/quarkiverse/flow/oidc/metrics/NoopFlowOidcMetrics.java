package io.quarkiverse.flow.oidc.metrics;

/**
 * Records nothing (the interface defaults). Used when Micrometer isn't present or Flow metrics are disabled (see
 * {@link FlowOidcMetrics#select}).
 */
public class NoopFlowOidcMetrics implements FlowOidcMetrics {

    public static final NoopFlowOidcMetrics INSTANCE = new NoopFlowOidcMetrics();
}
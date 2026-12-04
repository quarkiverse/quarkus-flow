package io.quarkiverse.flow.oidc.metrics;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.arc.DefaultBean;

/**
 * Records nothing (the interface defaults). Used when Micrometer isn't present.
 */
@ApplicationScoped
@DefaultBean
public class NoopFlowOidcMetrics implements FlowOidcMetrics {
}
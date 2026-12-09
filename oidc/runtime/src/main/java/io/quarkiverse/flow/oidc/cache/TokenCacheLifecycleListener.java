package io.quarkiverse.flow.oidc.cache;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCancelledEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowFailedEvent;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics.EvictionReason;

/**
 * Unlinks a workflow instance from the cached tokens when it ends, so tokens no other instance uses are evicted.
 * Suspended instances keep their links.
 */
@ApplicationScoped
public class TokenCacheLifecycleListener implements WorkflowExecutionListener {

    private final TokenCacheRepository tokenCache;
    private final FlowOidcMetrics metrics;

    @Inject
    public TokenCacheLifecycleListener(TokenCacheRepository tokenCache, Instance<FlowOidcMetrics> metrics) {
        this(tokenCache, FlowOidcMetrics.select(metrics));
    }

    public TokenCacheLifecycleListener(TokenCacheRepository tokenCache, FlowOidcMetrics metrics) {
        this.tokenCache = tokenCache;
        this.metrics = metrics;
    }

    @Override
    public void onWorkflowCompleted(WorkflowCompletedEvent ev) {
        unlink(ev);
    }

    @Override
    public void onWorkflowFailed(WorkflowFailedEvent ev) {
        unlink(ev);
    }

    @Override
    public void onWorkflowCancelled(WorkflowCancelledEvent ev) {
        unlink(ev);
    }

    private void unlink(WorkflowEvent ev) {
        int evicted = tokenCache.unlinkInstance(ev.workflowContext().instanceData().id());
        metrics.tokensEvicted(EvictionReason.ORPHAN, evicted);
    }
}

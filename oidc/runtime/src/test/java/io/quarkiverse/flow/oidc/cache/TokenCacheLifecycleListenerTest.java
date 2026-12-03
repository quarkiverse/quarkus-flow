package io.quarkiverse.flow.oidc.cache;

import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCancelledEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowSuspendedEvent;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics;
import io.quarkiverse.flow.oidc.metrics.FlowOidcMetrics.EvictionReason;

class TokenCacheLifecycleListenerTest {

    private TokenCacheRepository tokenCache;
    private FlowOidcMetrics metrics;
    private TokenCacheLifecycleListener listener;

    @BeforeEach
    void setUp() {
        tokenCache = mock(TokenCacheRepository.class);
        metrics = mock(FlowOidcMetrics.class);
        listener = new TokenCacheLifecycleListener(tokenCache, metrics);
    }

    @Test
    @DisplayName("completed_failed_and_cancelled_instances_are_unlinked")
    void completed_failed_and_cancelled_instances_are_unlinked() {
        listener.onWorkflowCompleted(event(WorkflowCompletedEvent.class, "completed"));
        listener.onWorkflowFailed(event(WorkflowFailedEvent.class, "failed"));
        listener.onWorkflowCancelled(event(WorkflowCancelledEvent.class, "cancelled"));

        verify(tokenCache).unlinkInstance("completed");
        verify(tokenCache).unlinkInstance("failed");
        verify(tokenCache).unlinkInstance("cancelled");
    }

    @Test
    @DisplayName("orphan_evictions_are_recorded")
    void orphan_evictions_are_recorded() {
        when(tokenCache.unlinkInstance("completed")).thenReturn(2);

        listener.onWorkflowCompleted(event(WorkflowCompletedEvent.class, "completed"));

        verify(metrics).tokensEvicted(EvictionReason.ORPHAN, 2);
    }

    @Test
    @DisplayName("suspended_instances_keep_their_links")
    void suspended_instances_keep_their_links() {
        listener.onWorkflowSuspended(event(WorkflowSuspendedEvent.class, "suspended"));

        verify(tokenCache, never()).unlinkInstance("suspended");
    }

    private static <E extends WorkflowEvent> E event(Class<E> type, String instanceId) {
        E event = mock(type, RETURNS_DEEP_STUBS);
        when(event.workflowContext().instanceData().id()).thenReturn(instanceId);
        return event;
    }
}

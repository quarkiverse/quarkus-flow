package io.quarkiverse.flow.tracing;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import cloud.openworkflow.sdk.impl.lifecycle.TaskCancelledEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskResumedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskRetriedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskStartedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskSuspendedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCancelledEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowResumedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowStartedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowStatusEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowSuspendedEvent;
import io.quarkiverse.flow.internal.FlowTraceProvider;
import io.quarkiverse.flow.internal.FlowTraceProvider.TraceIds;

/**
 * The single listener for tracing and lifecycle logging, so log lines can be correlated with the span of their event.
 * <p>
 * The order of the calls is fixed here instead of relying on listener priorities: on start events (workflow
 * started/resumed, task started/retried/resumed) the tracing runs first, so the span exists when the loggers run; on
 * end events (completed/failed/cancelled/suspended) the loggers run first, so the span hasn't been ended yet. Around the
 * logger calls, the trace ids of the event are put into the MDC under the keys Quarkus OpenTelemetry uses, and the
 * previous MDC is restored afterwards.
 * <p>
 * A failure of the tracing or of a logger is logged and doesn't stop the others.
 */
public final class FlowObservabilityListener implements WorkflowExecutionListener {

    private static final Logger LOG = LoggerFactory.getLogger(FlowObservabilityListener.class);

    private final FlowTraceProvider traceProvider;
    private final List<WorkflowExecutionListener> loggers;

    /**
     * @param traceProvider the trace provider, if any
     * @param loggers the enabled lifecycle loggers
     */
    public FlowObservabilityListener(FlowTraceProvider traceProvider, List<WorkflowExecutionListener> loggers) {
        this.traceProvider = traceProvider;
        this.loggers = List.copyOf(loggers);
    }

    /**
     * @return whether this listener has nothing to do, so it doesn't need to be registered
     */
    public boolean isEmpty() {
        return traceProvider == null && loggers.isEmpty();
    }

    @Override
    public void onWorkflowStarted(WorkflowStartedEvent ev) {
        trace(t -> t.onWorkflowStarted(ev));
        log(ev, l -> l.onWorkflowStarted(ev));
    }

    @Override
    public void onWorkflowResumed(WorkflowResumedEvent ev) {
        trace(t -> t.onWorkflowResumed(ev));
        log(ev, l -> l.onWorkflowResumed(ev));
    }

    @Override
    public void onWorkflowSuspended(WorkflowSuspendedEvent ev) {
        log(ev, l -> l.onWorkflowSuspended(ev));
        trace(t -> t.onWorkflowSuspended(ev));
    }

    @Override
    public void onWorkflowCompleted(WorkflowCompletedEvent ev) {
        log(ev, l -> l.onWorkflowCompleted(ev));
        trace(t -> t.onWorkflowCompleted(ev));
    }

    @Override
    public void onWorkflowFailed(WorkflowFailedEvent ev) {
        log(ev, l -> l.onWorkflowFailed(ev));
        trace(t -> t.onWorkflowFailed(ev));
    }

    @Override
    public void onWorkflowCancelled(WorkflowCancelledEvent ev) {
        log(ev, l -> l.onWorkflowCancelled(ev));
        trace(t -> t.onWorkflowCancelled(ev));
    }

    @Override
    public void onWorkflowStatusChanged(WorkflowStatusEvent ev) {
        trace(t -> t.onWorkflowStatusChanged(ev));
        log(ev, l -> l.onWorkflowStatusChanged(ev));
    }

    @Override
    public void onTaskStarted(TaskStartedEvent ev) {
        trace(t -> t.onTaskStarted(ev));
        log(ev, l -> l.onTaskStarted(ev));
    }

    @Override
    public void onTaskRetried(TaskRetriedEvent ev) {
        trace(t -> t.onTaskRetried(ev));
        log(ev, l -> l.onTaskRetried(ev));
    }

    @Override
    public void onTaskResumed(TaskResumedEvent ev) {
        trace(t -> t.onTaskResumed(ev));
        log(ev, l -> l.onTaskResumed(ev));
    }

    @Override
    public void onTaskSuspended(TaskSuspendedEvent ev) {
        log(ev, l -> l.onTaskSuspended(ev));
        trace(t -> t.onTaskSuspended(ev));
    }

    @Override
    public void onTaskCompleted(TaskCompletedEvent ev) {
        log(ev, l -> l.onTaskCompleted(ev));
        trace(t -> t.onTaskCompleted(ev));
    }

    @Override
    public void onTaskFailed(TaskFailedEvent ev) {
        log(ev, l -> l.onTaskFailed(ev));
        trace(t -> t.onTaskFailed(ev));
    }

    @Override
    public void onTaskCancelled(TaskCancelledEvent ev) {
        log(ev, l -> l.onTaskCancelled(ev));
        trace(t -> t.onTaskCancelled(ev));
    }

    @Override
    public void close() {
        if (traceProvider != null) {
            safely(traceProvider, WorkflowExecutionListener::close);
        }
        loggers.forEach(l -> safely(l, WorkflowExecutionListener::close));
    }

    private void trace(Consumer<FlowTraceProvider> call) {
        if (traceProvider != null) {
            safely(traceProvider, call);
        }
    }

    private void log(WorkflowEvent ev, Consumer<WorkflowExecutionListener> call) {
        if (loggers.isEmpty()) {
            return;
        }
        Optional<TraceIds> ids = traceIds(ev);
        if (ids.isEmpty()) {
            loggers.forEach(l -> safely(l, call));
            return;
        }
        Map<String, String> previous = MDC.getCopyOfContextMap();
        try {
            putTraceIds(ids.get());
            loggers.forEach(l -> safely(l, call));
        } finally {
            if (previous == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(previous);
            }
        }
    }

    private Optional<TraceIds> traceIds(WorkflowEvent ev) {
        if (traceProvider == null) {
            return Optional.empty();
        }
        try {
            return traceProvider.traceIds(ev);
        } catch (RuntimeException e) {
            LOG.warn("{}.traceIds failed for event {}", traceProvider.getClass().getName(), ev.type(), e);
            return Optional.empty();
        }
    }

    private static void putTraceIds(TraceIds ids) {
        MDC.put(FlowTraceProvider.TRACE_ID, ids.traceId());
        MDC.put(FlowTraceProvider.SPAN_ID, ids.spanId());
        MDC.put(FlowTraceProvider.SAMPLED, Boolean.toString(ids.sampled()));
        if (ids.parentId() != null) {
            MDC.put(FlowTraceProvider.PARENT_ID, ids.parentId());
        }
    }

    private static <T extends WorkflowExecutionListener> void safely(T listener, Consumer<? super T> call) {
        try {
            call.accept(listener);
        } catch (RuntimeException e) {
            LOG.warn("Listener {} failed", listener.getClass().getName(), e);
        }
    }
}

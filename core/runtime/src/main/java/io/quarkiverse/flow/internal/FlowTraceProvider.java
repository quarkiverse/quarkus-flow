package io.quarkiverse.flow.internal;

import java.util.Optional;

import cloud.openworkflow.sdk.impl.lifecycle.WorkflowEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;

/**
 * Traces workflow and task executions.
 * <p>
 * An implementation is a CDI bean. Quarkus Flow doesn't register it as a listener on its own: the
 * {@code FlowObservabilityListener} calls it, before the lifecycle loggers on start events and after them on end
 * events, so a log line always sees the span of its event while that span is still open.
 */
public interface FlowTraceProvider extends WorkflowExecutionListener {

    /**
     * MDC key of the trace id, as written by Quarkus OpenTelemetry.
     */
    String TRACE_ID = "traceId";

    /**
     * MDC key of the span id, as written by Quarkus OpenTelemetry.
     */
    String SPAN_ID = "spanId";

    /**
     * MDC key of the sampled flag, as written by Quarkus OpenTelemetry.
     */
    String SAMPLED = "sampled";

    /**
     * MDC key of the parent span id, as written by Quarkus OpenTelemetry.
     */
    String PARENT_ID = "parentId";

    /**
     * Returns the identifiers of the span that traces the event: the task's span for a task event, the workflow
     * instance's span otherwise.
     *
     * @param event a lifecycle event this tracing was notified of
     * @return the span identifiers, or empty when the event isn't traced
     */
    Optional<TraceIds> traceIds(WorkflowEvent event);

    /**
     * Identifiers of a span.
     *
     * @param traceId the trace id
     * @param spanId the span id
     * @param sampled whether the span is sampled
     * @param parentId the parent span id, or {@code null} for a root span
     */
    record TraceIds(String traceId, String spanId, boolean sampled, String parentId) {
    }
}

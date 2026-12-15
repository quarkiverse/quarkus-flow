package io.quarkiverse.flow.opentelemetry.runtime;

import jakarta.ws.rs.client.Invocation;

import org.eclipse.microprofile.config.ConfigProvider;

import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowContextData;
import io.quarkiverse.flow.internal.FlowHttpRequestDecorator;
import io.quarkiverse.flow.opentelemetry.runtime.config.FlowOTelConfig;

/**
 * Hands the {@code task.execute} span of an HTTP or OpenAPI call task over to the request that the task sends.
 * <p>
 * The request is built inside {@code CallableTask.apply} but sent later on a worker thread, where the task span is no
 * longer current. This decorator stores the task's OTel context on the request as the
 * {@value #TASK_CONTEXT_PROPERTY} property; {@link OTelTaskContextClientFilter} picks it up on the sending thread.
 * <p>
 * Does nothing when {@code quarkus.flow.otel.task-span-current} is {@code false} or the workflow is not instrumented.
 */
public class OTelTaskContextRequestDecorator implements FlowHttpRequestDecorator {

    static final String TASK_CONTEXT_PROPERTY = "io.quarkiverse.flow.otel.task-context";

    private final boolean enabled;

    public OTelTaskContextRequestDecorator() {
        this(ConfigProvider.getConfig()
                .getOptionalValue(FlowOTelConfig.QUARKUS_FLOW_OTEL_TASK_SPAN_CURRENT, Boolean.class)
                .orElse(true));
    }

    OTelTaskContextRequestDecorator(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public void decorate(Invocation.Builder request, WorkflowContextData workflowContext,
            TaskContextData taskContext) {
        if (!enabled) {
            return;
        }
        TaskSpanContexts.taskSpanContext(workflowContext, taskContext)
                .ifPresent(context -> request.property(TASK_CONTEXT_PROPERTY, context));
    }
}

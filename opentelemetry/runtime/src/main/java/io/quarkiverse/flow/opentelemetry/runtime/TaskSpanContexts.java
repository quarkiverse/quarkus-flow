package io.quarkiverse.flow.opentelemetry.runtime;

import java.util.Optional;

import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowContextData;
import io.opentelemetry.context.Context;

/**
 * Resolves the {@code task.execute} span that {@link OTelWorkflowExecutionListener} started for a running task.
 * <p>
 * Shared by {@link OTelTaskSpanProxy} and {@link OTelTaskContextRequestDecorator}, so both make the same span current
 * or hand it over to the HTTP client.
 */
final class TaskSpanContexts {

    private TaskSpanContexts() {
    }

    /**
     * @return the instrumentation context of the given task instance (position, iteration and retry attempt), if the
     *         workflow is instrumented and the task span has been started
     */
    static Optional<InstrumentationContext> taskInstrumentation(WorkflowContextData workflowContext,
            TaskContextData taskContext) {
        WorkflowInstrumentationContext ctx = WorkflowInstrumentationContext
                .getWorkflowInstrumentationContext(workflowContext.instanceData());
        if (ctx == null) {
            return Optional.empty();
        }
        InstrumentationContext taskCtx = ctx.getTaskInstanceContext(
                taskContext.position().jsonPointer(),
                taskContext.iteration(),
                taskContext.retryAttempt());
        if (taskCtx == null || taskCtx.getStartSpan() == null) {
            return Optional.empty();
        }
        return Optional.of(taskCtx);
    }

    /**
     * @return the OTel context holding the task span, on top of the context the span was started in
     */
    static Context taskSpanContext(InstrumentationContext taskCtx) {
        return taskCtx.getStartSpan().storeInContext(taskCtx.getParentContext());
    }

    /**
     * @return the OTel context holding the task span of the given task instance, if any
     */
    static Optional<Context> taskSpanContext(WorkflowContextData workflowContext, TaskContextData taskContext) {
        return taskInstrumentation(workflowContext, taskContext).map(TaskSpanContexts::taskSpanContext);
    }
}

package io.quarkiverse.flow.opentelemetry.runtime;

import java.util.concurrent.CompletableFuture;

import org.eclipse.microprofile.config.ConfigProvider;

import cloud.openworkflow.sdk.api.types.CallFunction;
import cloud.openworkflow.sdk.api.types.TaskBase;
import cloud.openworkflow.sdk.impl.executors.CallableTask;
import cloud.openworkflow.sdk.impl.executors.CallableTaskProxyBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.quarkiverse.flow.dsl.types.AgentFunction;
import io.quarkiverse.flow.dsl.types.CallJava;
import io.quarkiverse.flow.opentelemetry.runtime.config.FlowOTelConfig;
<<<<<<< HEAD
import io.serverlessworkflow.api.types.CallFunction;
import io.serverlessworkflow.api.types.CallGRPC;
import io.serverlessworkflow.api.types.CallHTTP;
import io.serverlessworkflow.api.types.CallOpenAPI;
import io.serverlessworkflow.api.types.TaskBase;
import io.serverlessworkflow.impl.WorkflowModel;
import io.serverlessworkflow.impl.executors.CallableTask;
import io.serverlessworkflow.impl.executors.CallableTaskProxyBuilder;
=======
>>>>>>> main

/**
 * Makes a call task's {@code task.execute} span current while the task body runs.
 * <p>
 * {@link OTelWorkflowExecutionListener} starts the task span in {@code onTaskStarted} but only records it in the
 * {@link WorkflowInstrumentationContext}. Without this proxy, {@code Span.current()} inside the task body is whatever
 * was current on the executing thread (usually nothing), so spans created by the body start new traces.
 * <p>
 * Controlled by {@code quarkus.flow.otel.task-span-current} (default {@code true}).
 * <p>
 * Applied to these call tasks:
 * <ul>
 * <li>Java function calls ({@code call: Java}, which is what the Java DSL's {@code function(..)}, {@code consume(..)}
 * and {@code agent(..)} produce, including the tasks of generated agentic workflows). Their body either runs inside
 * {@code apply} or is submitted to the workflow's managed executor from inside it, which carries the current context
 * over.</li>
 * <li>gRPC calls. The call is started synchronously inside {@code apply}, where the Quarkus gRPC tracing interceptor
 * reads the current context.</li>
 * <li>HTTP and OpenAPI calls. Work done inside {@code apply} (request decorators, auth providers) runs under the task
 * span. The request itself is sent later on a worker thread, so the client span is parented by the explicit handoff
 * done by {@link OTelTaskContextRequestDecorator} and {@link OTelTaskContextClientFilter}.</li>
 * </ul>
 * A2A, AsyncAPI and MCP calls are excluded, as is a {@code call: <function>} referring to a catalog or inline function,
 * which can resolve to any call type.
 * <p>
 * When the task future completes asynchronously, the context that was current when the proxy was entered is
 * re-attached on the completing thread before the workflow continues; see {@link #build(CallableTask)}.
 * <p>
 * Also stores a {@link FlowTaskSpanRef} in the context it makes current, so a LangChain4j agent invoked from the task
 * body can be detected and type the span as a GenAI {@code invoke_agent} operation at runtime. The ref is pre-seeded as
 * already typed when the task holds an {@link AgentFunction}, since {@code SpanUtils#enrichAgentCall} already typed the
 * span at build time in that case.
 */
public class OTelTaskSpanProxy implements CallableTaskProxyBuilder {

    /**
     * Lower than the fault tolerance proxy's default priority: proxies are applied in ascending priority order, so this
     * one wraps the task body directly and the fault tolerance proxy wraps it, making the span current on every retry.
     */
    static final int PRIORITY = 100;

    private final boolean enabled;

    public OTelTaskSpanProxy() {
        this(ConfigProvider.getConfig()
                .getOptionalValue(FlowOTelConfig.QUARKUS_FLOW_OTEL_TASK_SPAN_CURRENT, Boolean.class)
                .orElse(true));
    }

    OTelTaskSpanProxy(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public boolean accept(TaskBase taskBase) {
        if (!enabled) {
            return false;
        }
        if (taskBase instanceof CallFunction function) {
            return CallJava.JAVA_CALL_KEY.equals(function.getCall());
        }
        return (taskBase instanceof CallHTTP) || (taskBase instanceof CallOpenAPI) || (taskBase instanceof CallGRPC);
    }

    @Override
    public int priority() {
        return PRIORITY;
    }

    /**
     * Wraps the task so its span is current while {@code apply} runs.
     * <p>
     * When the returned future is not yet complete, the workflow continues on whichever thread completes it, usually a
     * worker of the workflow's managed executor. That worker's (duplicated) Vert.x context was set up from inside this
     * proxy's scope, so it holds the task span, and MicroProfile Context Propagation restores it there once the body
     * finishes. Without a reset, the following tasks would inherit this task's span. So the context that was current
     * when the proxy was entered is attached on the completing thread before the returned future completes.
     * <p>
     * That attach is left open only when the completing context still holds this task's {@link FlowTaskSpanRef}, which
     * means it is the context this task leaked. Closing it there would restore the task span, which brings the leak
     * back. Any other completing context is owned by someone else: a Java function can return a future that
     * application code, another thread pool or a Vert.x event loop completes. There the entry context is attached only
     * while the returned future completes, so the workflow still continues under it, and the completing thread's own
     * context is restored afterwards.
     */
    @Override
    public CallableTask build(CallableTask delegate) {
        return (workflowContext, taskContext, input) -> {
            InstrumentationContext taskSpanCtx = TaskSpanContexts.taskInstrumentation(workflowContext, taskContext)
                    .orElse(null);
            if (taskSpanCtx == null) {
                return delegate.apply(workflowContext, taskContext, input);
            }

            boolean alreadyTyped = CallJava.functionOf(taskContext.task())
                    .filter(AgentFunction.class::isInstance)
                    .isPresent();
            FlowTaskSpanRef taskSpanRef = new FlowTaskSpanRef(taskSpanCtx.getStartSpan(), alreadyTyped);
            Context taskSpanContext = TaskSpanContexts.taskSpanContext(taskSpanCtx)
                    .with(FlowTaskSpanRef.KEY, taskSpanRef);

            Context entryContext = Context.current();
            CompletableFuture<WorkflowModel> result;
            try (Scope ignored = taskSpanContext.makeCurrent()) {
                result = delegate.apply(workflowContext, taskContext, input);
            }
            if (result.isDone()) {
                return result;
            }
            CompletableFuture<WorkflowModel> reset = new CompletableFuture<>();
            result.whenComplete((value, error) -> {
                boolean isTaskContextLeaked = Context.current().get(FlowTaskSpanRef.KEY) == taskSpanRef;
                Scope entryScope = entryContext.makeCurrent();
                try {
                    if (error != null) {
                        reset.completeExceptionally(error);
                    } else {
                        reset.complete(value);
                    }
                } finally {
                    if (!isTaskContextLeaked) {
                        entryScope.close();
                    }
                }
            });
            return reset;
        };
    }
}

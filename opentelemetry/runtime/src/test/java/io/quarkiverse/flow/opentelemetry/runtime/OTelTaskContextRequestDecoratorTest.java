package io.quarkiverse.flow.opentelemetry.runtime;

import static io.quarkiverse.flow.opentelemetry.runtime.OTelTaskContextRequestDecorator.TASK_CONTEXT_PROPERTY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import jakarta.ws.rs.client.Invocation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowMutableInstance;
import cloud.openworkflow.sdk.impl.WorkflowMutablePosition;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.sdk.trace.SdkTracerProvider;

@DisplayName("OTelTaskContextRequestDecorator")
class OTelTaskContextRequestDecoratorTest {

    private static final ContextKey<String> PARENT_MARKER = ContextKey.named("parent-marker");

    private final SdkTracerProvider tracerProvider = SdkTracerProvider.builder().build();
    private final Tracer tracer = tracerProvider.get("test");

    @AfterEach
    void closeTracerProvider() {
        tracerProvider.close();
    }

    @Test
    @DisplayName("test_stores_the_task_context_of_the_exact_task_instance_on_the_request")
    void test_stores_the_task_context_of_the_exact_task_instance_on_the_request() {
        Span taskSpan = tracer.spanBuilder("task").startSpan();
        Context parentContext = Context.root().with(PARENT_MARKER, "parent");
        InstrumentationContext taskCtx = mock(InstrumentationContext.class);
        when(taskCtx.getStartSpan()).thenReturn(taskSpan);
        when(taskCtx.getParentContext()).thenReturn(parentContext);
        WorkflowInstrumentationContext wfCtx = mock(WorkflowInstrumentationContext.class);
        when(wfCtx.getTaskInstanceContext("/do/1/callEcho", 2, 3)).thenReturn(taskCtx);
        Invocation.Builder request = mock(Invocation.Builder.class);

        new OTelTaskContextRequestDecorator(true).decorate(request, workflow(Optional.of(wfCtx)),
                task("/do/1/callEcho", 2, 3));

        ArgumentCaptor<Object> property = ArgumentCaptor.forClass(Object.class);
        verify(request).property(eq(TASK_CONTEXT_PROPERTY), property.capture());
        assertThat(property.getValue()).isInstanceOf(Context.class);
        Context stored = (Context) property.getValue();
        assertThat(Span.fromContext(stored)).isSameAs(taskSpan);
        assertThat(stored.get(PARENT_MARKER)).isEqualTo("parent");
        taskSpan.end();
    }

    @Test
    @DisplayName("test_does_nothing_when_the_task_span_is_not_current_by_configuration")
    void test_does_nothing_when_the_task_span_is_not_current_by_configuration() {
        WorkflowContext workflow = mock(WorkflowContext.class);
        Invocation.Builder request = mock(Invocation.Builder.class);

        new OTelTaskContextRequestDecorator(false).decorate(request, workflow, task("/do/0/call", 0, 0));

        verify(request, never()).property(anyString(), any());
        verify(workflow, never()).instanceData();
    }

    @Test
    @DisplayName("test_does_nothing_without_an_instrumentation_context")
    void test_does_nothing_without_an_instrumentation_context() {
        Invocation.Builder request = mock(Invocation.Builder.class);

        new OTelTaskContextRequestDecorator(true).decorate(request, workflow(Optional.empty()), task("/do/0/call", 0, 0));

        verify(request, never()).property(anyString(), any());
    }

    @Test
    @DisplayName("test_does_nothing_when_the_task_span_was_not_started")
    void test_does_nothing_when_the_task_span_was_not_started() {
        WorkflowInstrumentationContext wfCtx = mock(WorkflowInstrumentationContext.class);
        when(wfCtx.getTaskInstanceContext(anyString(), anyInt(), anyInt())).thenReturn(null);
        Invocation.Builder request = mock(Invocation.Builder.class);

        new OTelTaskContextRequestDecorator(true).decorate(request, workflow(Optional.of(wfCtx)), task("/do/0/call", 0, 0));

        verify(request, never()).property(anyString(), any());
    }

    private static WorkflowContext workflow(Optional<WorkflowInstrumentationContext> instrumentation) {
        WorkflowMutableInstance instanceData = mock(WorkflowMutableInstance.class);
        when(instanceData.findMetadata("OTEL_CONTEXT", WorkflowInstrumentationContext.class)).thenReturn(instrumentation);
        WorkflowContext workflow = mock(WorkflowContext.class);
        when(workflow.instanceData()).thenReturn(instanceData);
        return workflow;
    }

    private static TaskContext task(String jsonPointer, int iteration, int retryAttempt) {
        TaskContext task = mock(TaskContext.class);
        WorkflowMutablePosition position = mock(WorkflowMutablePosition.class);
        when(position.jsonPointer()).thenReturn(jsonPointer);
        when(task.position()).thenReturn(position);
        when(task.iteration()).thenReturn(iteration);
        when(task.retryAttempt()).thenReturn(retryAttempt);
        return task;
    }
}

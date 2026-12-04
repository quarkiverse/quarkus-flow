package io.quarkiverse.flow.opentelemetry.runtime;

import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_AGENT_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GenAiOperationNameIncubatingValues.INVOKE_AGENT;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.GEN_AI_INVOKE_AGENT_EVENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import cloud.openworkflow.sdk.api.types.CallA2A;
import cloud.openworkflow.sdk.api.types.CallAsyncAPI;
import cloud.openworkflow.sdk.api.types.CallFunction;
import cloud.openworkflow.sdk.api.types.CallGRPC;
import cloud.openworkflow.sdk.api.types.CallHTTP;
import cloud.openworkflow.sdk.api.types.CallMCP;
import cloud.openworkflow.sdk.api.types.CallOpenAPI;
import cloud.openworkflow.sdk.api.types.TaskBase;
import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowMutableInstance;
import cloud.openworkflow.sdk.impl.WorkflowMutablePosition;
import cloud.openworkflow.sdk.impl.executors.CallableTask;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanBuilder;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.quarkiverse.flow.dsl.types.AgentFunction;
import io.quarkiverse.flow.dsl.types.CallJava;

@DisplayName("OTelTaskSpanProxy")
class OTelTaskSpanProxyTest {

    private final Tracer tracer = SdkTracerProvider.builder().build().get("test");

    @ParameterizedTest(name = "{0}")
    @MethodSource("javaFunctionCallTasks")
    @DisplayName("should accept Java function call tasks")
    void accept_javaFunctionCallTasks(String name, TaskBase task) {
        assertThat(new OTelTaskSpanProxy(true).accept(task)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("otherCallTasks")
    @DisplayName("should not accept call tasks that may finish their work after apply returns")
    void accept_rejectsOtherCallTasks(String name, TaskBase task) {
        assertThat(new OTelTaskSpanProxy(true).accept(task)).isFalse();
    }

    static Stream<Arguments> javaFunctionCallTasks() {
        return Stream.of(Arguments.of("call Java", new CallFunction().withCall(CallJava.JAVA_CALL_KEY)));
    }

    static Stream<Arguments> otherCallTasks() {
        return Stream.of(
                Arguments.of("call catalog function", new CallFunction().withCall("getPet:1.0.0@default")),
                Arguments.of("call inline function", new CallFunction().withCall("getPet")),
                Arguments.of("no task", null),
                Arguments.of("call http", new CallHTTP()),
                Arguments.of("call openapi", new CallOpenAPI()),
                Arguments.of("call grpc", new CallGRPC()),
                Arguments.of("call a2a", new CallA2A()),
                Arguments.of("call asyncapi", new CallAsyncAPI()),
                Arguments.of("call mcp", new CallMCP()));
    }

    @Test
    @DisplayName("should accept no task when disabled")
    void accept_returnsFalseWhenDisabled() {
        OTelTaskSpanProxy proxy = new OTelTaskSpanProxy(false);
        assertThat(proxy.accept(new CallFunction().withCall(CallJava.JAVA_CALL_KEY))).isFalse();
    }

    @Test
    @DisplayName("should run the delegate unchanged when the workflow has no instrumentation context")
    void build_runsDelegateWithoutInstrumentationContext() throws Exception {
        WorkflowMutableInstance instanceData = mock(WorkflowMutableInstance.class);
        when(instanceData.findMetadata("OTEL_CONTEXT", WorkflowInstrumentationContext.class))
                .thenReturn(java.util.Optional.empty());
        WorkflowContext workflowContext = mock(WorkflowContext.class);
        when(workflowContext.instanceData()).thenReturn(instanceData);
        WorkflowModel output = mock(WorkflowModel.class);

        CallableTask wrapped = new OTelTaskSpanProxy(true).build((wf, task, input) -> {
            assertThat(Span.current().getSpanContext().isValid()).isFalse();
            return CompletableFuture.completedFuture(output);
        });

        assertThat(wrapped.apply(workflowContext, mock(TaskContext.class), mock(WorkflowModel.class)).get())
                .isSameAs(output);
    }

    @Test
    @DisplayName("should have priority 100")
    void priority_is100() {
        OTelTaskSpanProxy proxy = new OTelTaskSpanProxy(true);
        assertThat(proxy.priority()).isEqualTo(100);
    }

    @Test
    @DisplayName("should make task span current while executing task delegate")
    void build_makesTaskSpanCurrentInDelegate() throws Exception {
        OTelTaskSpanProxy proxy = new OTelTaskSpanProxy(true);

        Span expectedSpan = tracer.spanBuilder("test-task-span").startSpan();

        InstrumentationContext taskCtx = mock(InstrumentationContext.class);
        when(taskCtx.getStartSpan()).thenReturn(expectedSpan);
        when(taskCtx.getParentContext()).thenReturn(Context.root());

        WorkflowInstrumentationContext wfCtx = mock(WorkflowInstrumentationContext.class);
        when(wfCtx.getTaskInstanceContext(any(), any(Integer.class), any(Integer.class))).thenReturn(taskCtx);

        WorkflowMutableInstance instanceData = mock(WorkflowMutableInstance.class);
        when(instanceData.findMetadata("OTEL_CONTEXT", WorkflowInstrumentationContext.class))
                .thenReturn(java.util.Optional.of(wfCtx));
        WorkflowContext workflowContext = mock(WorkflowContext.class);
        when(workflowContext.instanceData()).thenReturn(instanceData);

        try {
            CallableTask delegate = (wf, task, input) -> {
                Span activeSpan = Span.current();
                assertThat(activeSpan.getSpanContext().getSpanId())
                        .isEqualTo(expectedSpan.getSpanContext().getSpanId());
                return CompletableFuture.completedFuture(mock(WorkflowModel.class));
            };

            CallableTask wrapped = proxy.build(delegate);

            TaskContext taskContext = mock(TaskContext.class);
            WorkflowMutablePosition position = mock(WorkflowMutablePosition.class);
            when(position.jsonPointer()).thenReturn("/do/0/test");
            when(taskContext.position()).thenReturn(position);
            when(taskContext.iteration()).thenReturn(0);
            when(taskContext.retryAttempt()).thenReturn(0);

            wrapped.apply(workflowContext, taskContext, mock(WorkflowModel.class)).get();

            assertThat(Span.current().getSpanContext().isValid())
                    .as("the task span is no longer current once the task body returns")
                    .isFalse();
        } finally {
            expectedSpan.end();
        }
    }

    @Test
    @DisplayName("should store a FlowTaskSpanRef resolving to the task span while the delegate runs, and none after")
    void build_storesFlowTaskSpanRefForDelegate() throws Exception {
        OTelTaskSpanProxy proxy = new OTelTaskSpanProxy(true);

        Span expectedSpan = tracer.spanBuilder("test-task-span").startSpan();

        InstrumentationContext taskCtx = mock(InstrumentationContext.class);
        when(taskCtx.getStartSpan()).thenReturn(expectedSpan);
        when(taskCtx.getParentContext()).thenReturn(Context.root());

        WorkflowInstrumentationContext wfCtx = mock(WorkflowInstrumentationContext.class);
        when(wfCtx.getTaskInstanceContext(any(), any(Integer.class), any(Integer.class))).thenReturn(taskCtx);

        WorkflowMutableInstance instanceData = mock(WorkflowMutableInstance.class);
        when(instanceData.findMetadata("OTEL_CONTEXT", WorkflowInstrumentationContext.class))
                .thenReturn(java.util.Optional.of(wfCtx));
        WorkflowContext workflowContext = mock(WorkflowContext.class);
        when(workflowContext.instanceData()).thenReturn(instanceData);

        try {
            CallableTask delegate = (wf, task, input) -> {
                assertThat(FlowTaskSpanRef.of(Context.current()))
                        .isPresent()
                        .get()
                        .extracting(FlowTaskSpanRef::span)
                        .isSameAs(expectedSpan);
                return CompletableFuture.completedFuture(mock(WorkflowModel.class));
            };

            CallableTask wrapped = proxy.build(delegate);

            TaskContext taskContext = mock(TaskContext.class);
            WorkflowMutablePosition position = mock(WorkflowMutablePosition.class);
            when(position.jsonPointer()).thenReturn("/do/0/test");
            when(taskContext.position()).thenReturn(position);
            when(taskContext.iteration()).thenReturn(0);
            when(taskContext.retryAttempt()).thenReturn(0);

            wrapped.apply(workflowContext, taskContext, mock(WorkflowModel.class)).get();

            assertThat(FlowTaskSpanRef.of(Context.current()))
                    .as("the FlowTaskSpanRef no longer resolves once the task body returns")
                    .isEmpty();
        } finally {
            expectedSpan.end();
        }
    }

    @Test
    @DisplayName("should pre-seed the FlowTaskSpanRef as already typed for agent(..) tasks, "
            + "so runtime detection of a differently-named leaf agent call cannot overwrite the task's attributes")
    void build_preSeedsAlreadyTypedForAgentTasks_soRuntimeDetectionCannotOverwriteTaskName() throws Exception {
        InMemorySpanExporter exporter = InMemorySpanExporter.create();
        SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
                .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                .build();
        Tracer agentTracer = tracerProvider.get("test");

        AgentFunction<Object, Object> agentFunction = (input, wfCtx, tCtx) -> input;
        CallFunction agentTask = CallJava.function(agentFunction, Object.class);

        OTelTaskSpanProxy proxy = new OTelTaskSpanProxy(true);

        SpanBuilder spanBuilder = agentTracer.spanBuilder("test-task-span");
        SpanUtils.enrichAgentCall(spanBuilder, agentTask, "taskAgentName");
        Span expectedSpan = spanBuilder.startSpan();

        InstrumentationContext taskCtx = mock(InstrumentationContext.class);
        when(taskCtx.getStartSpan()).thenReturn(expectedSpan);
        when(taskCtx.getParentContext()).thenReturn(Context.root());

        WorkflowInstrumentationContext wfCtx = mock(WorkflowInstrumentationContext.class);
        when(wfCtx.getTaskInstanceContext(any(), any(Integer.class), any(Integer.class))).thenReturn(taskCtx);

        WorkflowMutableInstance instanceData = mock(WorkflowMutableInstance.class);
        when(instanceData.findMetadata("OTEL_CONTEXT", WorkflowInstrumentationContext.class))
                .thenReturn(java.util.Optional.of(wfCtx));
        WorkflowContext workflowContext = mock(WorkflowContext.class);
        when(workflowContext.instanceData()).thenReturn(instanceData);

        try {
            CallableTask delegate = (wf, task, input) -> {
                new OTelAgentInvocationListener(true).onAgentInvoked("leafAgentName");
                return CompletableFuture.completedFuture(mock(WorkflowModel.class));
            };

            CallableTask wrapped = proxy.build(delegate);

            TaskContext taskContext = mock(TaskContext.class);
            when(taskContext.task()).thenReturn(agentTask);
            WorkflowMutablePosition position = mock(WorkflowMutablePosition.class);
            when(position.jsonPointer()).thenReturn("/do/0/test");
            when(taskContext.position()).thenReturn(position);
            when(taskContext.iteration()).thenReturn(0);
            when(taskContext.retryAttempt()).thenReturn(0);

            wrapped.apply(workflowContext, taskContext, mock(WorkflowModel.class)).get();
        } finally {
            expectedSpan.end();
        }

        try {
            SpanData spanData = exporter.getFinishedSpanItems().stream().findFirst().orElseThrow();
            OpenTelemetryAssertions.assertThat(spanData)
                    .hasAttribute(GEN_AI_OPERATION_NAME, INVOKE_AGENT)
                    .hasAttribute(GEN_AI_AGENT_NAME, "taskAgentName");
            assertThat(spanData.getEvents())
                    .extracting(EventData::getName)
                    .containsExactly(GEN_AI_INVOKE_AGENT_EVENT);
            assertThat(spanData.getEvents())
                    .extracting(event -> event.getAttributes().get(GEN_AI_AGENT_NAME))
                    .containsExactly("leafAgentName");
        } finally {
            tracerProvider.close();
        }
    }
}

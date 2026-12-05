package io.quarkiverse.flow.opentelemetry.runtime;

import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_AGENT_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GenAiOperationNameIncubatingValues.INVOKE_AGENT;
import static io.quarkiverse.flow.opentelemetry.runtime.SpanConstants.GEN_AI_INVOKE_AGENT_EVENT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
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

    private static final ContextKey<String> ENTRY_MARKER = ContextKey.named("entry-marker");
    private static final ContextKey<String> FOREIGN_MARKER = ContextKey.named("foreign-marker");

    private final Tracer tracer = SdkTracerProvider.builder().build().get("test");

    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedCallTasks")
    @DisplayName("should accept Java, HTTP, OpenAPI and gRPC call tasks")
    void accept_supportedCallTasks(String name, TaskBase task) {
        assertThat(new OTelTaskSpanProxy(true).accept(task)).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("otherCallTasks")
    @DisplayName("should not accept call tasks without a Quarkus Flow integration, or that may resolve to any call type")
    void accept_rejectsOtherCallTasks(String name, TaskBase task) {
        assertThat(new OTelTaskSpanProxy(true).accept(task)).isFalse();
    }

    static Stream<Arguments> supportedCallTasks() {
        return Stream.of(
                Arguments.of("call Java", new CallFunction().withCall(CallJava.JAVA_CALL_KEY)),
                Arguments.of("call http", new CallHTTP()),
                Arguments.of("call openapi", new CallOpenAPI()),
                Arguments.of("call grpc", new CallGRPC()));
    }

    static Stream<Arguments> otherCallTasks() {
        return Stream.of(
                Arguments.of("call catalog function", new CallFunction().withCall("getPet:1.0.0@default")),
                Arguments.of("call inline function", new CallFunction().withCall("getPet")),
                Arguments.of("no task", null),
                Arguments.of("call a2a", new CallA2A()),
                Arguments.of("call asyncapi", new CallAsyncAPI()),
                Arguments.of("call mcp", new CallMCP()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("supportedCallTasks")
    @DisplayName("should accept no task when disabled")
    void accept_returnsFalseWhenDisabled(String name, TaskBase task) {
        assertThat(new OTelTaskSpanProxy(false).accept(task)).isFalse();
    }

    @Test
    @DisplayName("should return an already completed future as is")
    void build_returnsCompletedFutureAsIs() {
        Span taskSpan = tracer.spanBuilder("test-task-span").startSpan();
        try {
            CompletableFuture<WorkflowModel> completed = CompletableFuture.completedFuture(mock(WorkflowModel.class));
            CallableTask wrapped = new OTelTaskSpanProxy(true).build((wf, task, input) -> completed);

            assertThat(wrapped.apply(instrumentedWorkflow(taskSpan), taskAt("/do/0/test"), mock(WorkflowModel.class)))
                    .isSameAs(completed);
        } finally {
            taskSpan.end();
        }
    }

    @Test
    @DisplayName("should re-attach the entry context on the completing thread when the task completes asynchronously")
    void build_reattachesEntryContextOnAsynchronousCompletion() throws Exception {
        Span taskSpan = tracer.spanBuilder("test-task-span").startSpan();
        ExecutorService worker = Executors.newSingleThreadExecutor();
        Context entryContext = Context.root().with(ENTRY_MARKER, "entry");
        try (Scope ignored = entryContext.makeCurrent()) {
            CountDownLatch release = new CountDownLatch(1);
            CallableTask wrapped = new OTelTaskSpanProxy(true).build((wf, task, input) -> {
                // Like a body submitted to the managed executor: the worker ends up with the task context current
                Context submittedFrom = Context.current();
                return CompletableFuture.supplyAsync(() -> {
                    submittedFrom.makeCurrent();
                    await(release);
                    return mock(WorkflowModel.class);
                }, worker);
            });

            AtomicReference<Context> continuedWith = new AtomicReference<>();
            AtomicReference<Thread> continuedOn = new AtomicReference<>();
            CompletableFuture<WorkflowModel> result = wrapped.apply(instrumentedWorkflow(taskSpan),
                    taskAt("/do/0/test"), mock(WorkflowModel.class));
            CompletableFuture<Void> continuation = result.thenRun(() -> {
                continuedWith.set(Context.current());
                continuedOn.set(Thread.currentThread());
            });
            release.countDown();
            continuation.get(5, TimeUnit.SECONDS);

            assertThat(continuedOn.get())
                    .as("the workflow continues on the thread that completed the task")
                    .isNotSameAs(Thread.currentThread());
            assertThat(continuedWith.get().get(ENTRY_MARKER)).isEqualTo("entry");
            assertThat(Span.fromContext(continuedWith.get()).getSpanContext().isValid())
                    .as("the task span does not leak into what runs after the task")
                    .isFalse();
            assertThat(worker.submit(() -> Context.current().get(ENTRY_MARKER)).get())
                    .as("the entry context stays attached on the completing thread")
                    .isEqualTo("entry");
        } finally {
            worker.shutdownNow();
            taskSpan.end();
        }
    }

    @Test
    @DisplayName("should restore the completing thread's own context when a future it does not share with Flow completes the task")
    void build_restoresForeignContextOnAsynchronousCompletion() throws Exception {
        Span taskSpan = tracer.spanBuilder("test-task-span").startSpan();
        ExecutorService application = Executors.newSingleThreadExecutor();
        Context entryContext = Context.root().with(ENTRY_MARKER, "entry");
        try (Scope ignored = entryContext.makeCurrent()) {
            // Like a Java function returning a future that application code (another pool, an event loop) completes
            CompletableFuture<WorkflowModel> userFuture = new CompletableFuture<>();
            CallableTask wrapped = new OTelTaskSpanProxy(true).build((wf, task, input) -> userFuture);

            AtomicReference<Context> continuedWith = new AtomicReference<>();
            CompletableFuture<Void> continuation = wrapped.apply(instrumentedWorkflow(taskSpan),
                    taskAt("/do/0/test"), mock(WorkflowModel.class))
                    .thenRun(() -> continuedWith.set(Context.current()));

            Context afterComplete = application.submit(() -> {
                // The application thread's own context, which Flow does not own
                Context.root().with(FOREIGN_MARKER, "foreign").makeCurrent();
                userFuture.complete(mock(WorkflowModel.class));
                return Context.current();
            }).get(5, TimeUnit.SECONDS);
            continuation.get(5, TimeUnit.SECONDS);

            assertThat(continuedWith.get().get(ENTRY_MARKER))
                    .as("the workflow continues with the entry context")
                    .isEqualTo("entry");
            assertThat(Span.fromContext(continuedWith.get()).getSpanContext().isValid())
                    .as("the task span does not leak into what runs after the task")
                    .isFalse();
            assertThat(afterComplete.get(FOREIGN_MARKER))
                    .as("code after complete() keeps its own context")
                    .isEqualTo("foreign");
            assertThat(application.submit(() -> Context.current().get(FOREIGN_MARKER)).get(5, TimeUnit.SECONDS))
                    .as("the entry context is not left attached on a thread Flow does not own")
                    .isEqualTo("foreign");
        } finally {
            application.shutdownNow();
            taskSpan.end();
        }
    }

    @Test
    @DisplayName("should propagate the failure of a task that completes asynchronously")
    void build_propagatesAsynchronousFailure() {
        Span taskSpan = tracer.spanBuilder("test-task-span").startSpan();
        IllegalStateException failure = new IllegalStateException("boom");
        try {
            CompletableFuture<WorkflowModel> pending = new CompletableFuture<>();
            CallableTask wrapped = new OTelTaskSpanProxy(true).build((wf, task, input) -> pending);

            CompletableFuture<WorkflowModel> result = wrapped.apply(instrumentedWorkflow(taskSpan),
                    taskAt("/do/0/test"), mock(WorkflowModel.class));
            assertThat(result).isNotSameAs(pending).isNotDone();

            pending.completeExceptionally(failure);

            assertThat(result).isCompletedExceptionally();
            assertThatThrownBy(result::join).hasRootCause(failure);
        } finally {
            taskSpan.end();
        }
    }

    @Test
    @DisplayName("should return the delegate's future unchanged when the task span is not found")
    void build_returnsDelegateFutureWithoutTaskSpan() {
        WorkflowInstrumentationContext wfCtx = mock(WorkflowInstrumentationContext.class);
        WorkflowMutableInstance instanceData = mock(WorkflowMutableInstance.class);
        when(instanceData.findMetadata("OTEL_CONTEXT", WorkflowInstrumentationContext.class))
                .thenReturn(java.util.Optional.of(wfCtx));
        WorkflowContext workflowContext = mock(WorkflowContext.class);
        when(workflowContext.instanceData()).thenReturn(instanceData);
        CompletableFuture<WorkflowModel> pending = new CompletableFuture<>();

        CallableTask wrapped = new OTelTaskSpanProxy(true).build((wf, task, input) -> pending);

        assertThat(wrapped.apply(workflowContext, taskAt("/do/0/test"), mock(WorkflowModel.class))).isSameAs(pending);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("latch not released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static WorkflowContext instrumentedWorkflow(Span taskSpan) {
        InstrumentationContext taskCtx = mock(InstrumentationContext.class);
        when(taskCtx.getStartSpan()).thenReturn(taskSpan);
        when(taskCtx.getParentContext()).thenReturn(Context.root());

        WorkflowInstrumentationContext wfCtx = mock(WorkflowInstrumentationContext.class);
        when(wfCtx.getTaskInstanceContext(any(), any(Integer.class), any(Integer.class))).thenReturn(taskCtx);

        WorkflowMutableInstance instanceData = mock(WorkflowMutableInstance.class);
        when(instanceData.findMetadata("OTEL_CONTEXT", WorkflowInstrumentationContext.class))
                .thenReturn(java.util.Optional.of(wfCtx));
        WorkflowContext workflowContext = mock(WorkflowContext.class);
        when(workflowContext.instanceData()).thenReturn(instanceData);
        return workflowContext;
    }

    private static TaskContext taskAt(String jsonPointer) {
        TaskContext taskContext = mock(TaskContext.class);
        WorkflowMutablePosition position = mock(WorkflowMutablePosition.class);
        when(position.jsonPointer()).thenReturn(jsonPointer);
        when(taskContext.position()).thenReturn(position);
        return taskContext;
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

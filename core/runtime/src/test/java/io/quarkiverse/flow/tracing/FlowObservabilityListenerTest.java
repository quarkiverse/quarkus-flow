package io.quarkiverse.flow.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.lifecycle.TaskCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskStartedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowStartedEvent;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import io.quarkiverse.flow.internal.FlowTraceProvider;

@DisplayName("FlowObservabilityListener")
class FlowObservabilityListenerTest {

    private final List<String> calls = new CopyOnWriteArrayList<>();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("loggers_see_the_open_span_of_every_event")
    void loggers_see_the_open_span_of_every_event() {
        FakeTraceProvider tracing = new FakeTraceProvider();
        RecordingLogger logger = new RecordingLogger();

        run(successWorkflow(), new FlowObservabilityListener(tracing, List.of(logger)));

        assertThat(logger.records).extracting(LogRecord::event).containsExactly(
                "workflowStarted", "taskStarted", "taskCompleted", "workflowCompleted");
        assertThat(logger.records).allSatisfy(r -> {
            assertThat(r.traceId()).as(r.event()).isEqualTo(FakeTraceProvider.TRACE_ID);
            assertThat(r.spanId()).as(r.event()).isEqualTo(r.expectedSpanId());
            assertThat(r.sampled()).as(r.event()).isEqualTo("true");
        });
    }

    @Test
    @DisplayName("tracing_runs_before_loggers_on_start_events_and_after_them_on_end_events")
    void tracing_runs_before_loggers_on_start_events_and_after_them_on_end_events() {
        run(successWorkflow(),
                new FlowObservabilityListener(new FakeTraceProvider(), List.of(new RecordingLogger())));

        assertThat(calls).containsExactly(
                "trace:workflowStarted", "log:workflowStarted",
                "trace:taskStarted", "log:taskStarted",
                "log:taskCompleted", "trace:taskCompleted",
                "log:workflowCompleted", "trace:workflowCompleted");
    }

    @Test
    @DisplayName("loggers_see_the_open_span_on_failure")
    void loggers_see_the_open_span_on_failure() {
        RecordingLogger logger = new RecordingLogger();
        Workflow workflow = FlowWorkflowBuilder.workflow("observability-failure")
                .tasks(t -> t.raise("boom", r -> r.error(
                        e -> e.type(URI.create("http://example.com/error")).status(500))))
                .build();

        try (WorkflowApplication app = newApplication(
                new FlowObservabilityListener(new FakeTraceProvider(), List.of(logger)))) {
            assertThatThrownBy(() -> app.workflowDefinition(workflow).instance(Map.of()).start().join());
        }

        assertThat(logger.records).extracting(LogRecord::event).contains("taskFailed", "workflowFailed");
        assertThat(logger.records).allSatisfy(r -> assertThat(r.spanId()).as(r.event()).isEqualTo(r.expectedSpanId()));
    }

    @Test
    @DisplayName("mdc_is_restored_after_each_event")
    void mdc_is_restored_after_each_event() {
        MDC.put("caller", "kept");
        FakeTraceProvider tracing = new FakeTraceProvider();
        RecordingLogger logger = new RecordingLogger();
        FlowObservabilityListener listener = new FlowObservabilityListener(tracing, List.of(logger));

        run(successWorkflow(), listener);

        assertThat(logger.records).allSatisfy(r -> assertThat(r.caller()).as(r.event()).isEqualTo("kept"));
        assertThat(MDC.get("caller")).isEqualTo("kept");
        assertThat(MDC.get(FlowTraceProvider.TRACE_ID)).isNull();
    }

    @Test
    @DisplayName("loggers_run_without_trace_ids_when_there_is_no_tracing")
    void loggers_run_without_trace_ids_when_there_is_no_tracing() {
        RecordingLogger logger = new RecordingLogger();

        run(successWorkflow(), new FlowObservabilityListener(null, List.of(logger)));

        assertThat(logger.records).isNotEmpty()
                .allSatisfy(r -> assertThat(r.traceId()).as(r.event()).isNull());
    }

    @Test
    @DisplayName("a_failing_logger_does_not_stop_the_other_logger_or_the_tracing")
    void a_failing_logger_does_not_stop_the_other_logger_or_the_tracing() {
        FakeTraceProvider tracing = new FakeTraceProvider();
        RecordingLogger logger = new RecordingLogger();
        WorkflowExecutionListener failing = new WorkflowExecutionListener() {
            @Override
            public void onTaskCompleted(TaskCompletedEvent ev) {
                throw new IllegalStateException("logger failure");
            }
        };

        run(successWorkflow(), new FlowObservabilityListener(tracing, List.of(failing, logger)));

        assertThat(logger.records).extracting(LogRecord::event).contains("taskCompleted");
        assertThat(calls).contains("trace:taskCompleted", "trace:workflowCompleted");
        assertThat(tracing.openSpans).isEmpty();
    }

    @Test
    @DisplayName("is_empty_without_tracing_and_loggers")
    void is_empty_without_tracing_and_loggers() {
        assertThat(new FlowObservabilityListener(null, List.of()).isEmpty()).isTrue();
        assertThat(new FlowObservabilityListener(new FakeTraceProvider(), List.of()).isEmpty()).isFalse();
        assertThat(new FlowObservabilityListener(null, List.of(new RecordingLogger())).isEmpty()).isFalse();
    }

    private static Workflow successWorkflow() {
        return FlowWorkflowBuilder.workflow("observability-success")
                .tasks(t -> t.set("first", s -> s.expr(Map.of("value", 1))))
                .build();
    }

    private static void run(Workflow workflow, WorkflowExecutionListener listener) {
        try (WorkflowApplication app = newApplication(listener)) {
            app.workflowDefinition(workflow).instance(Map.of()).start().join();
        }
    }

    private static WorkflowApplication newApplication(WorkflowExecutionListener listener) {
        return WorkflowApplication.builder()
                .withListener(listener)
                .disableLifeCycleCEPublishing()
                .build();
    }

    private static String spanIdOf(WorkflowEvent ev) {
        return ev instanceof TaskEvent task
                ? "task:" + task.taskContext().position().jsonPointer()
                : "workflow:" + ev.workflowContext().instanceData().id();
    }

    /**
     * Opens a span on start events and ends it on end events, and only reports the ids of an open span, like the
     * OpenTelemetry integration does.
     */
    private final class FakeTraceProvider implements FlowTraceProvider {

        static final String TRACE_ID = "trace-1";

        final Set<String> openSpans = ConcurrentHashMap.newKeySet();

        @Override
        public Optional<TraceIds> traceIds(WorkflowEvent event) {
            String spanId = spanIdOf(event);
            return openSpans.contains(spanId)
                    ? Optional.of(new TraceIds(TRACE_ID, spanId, true, null))
                    : Optional.empty();
        }

        @Override
        public void onWorkflowStarted(WorkflowStartedEvent ev) {
            calls.add("trace:workflowStarted");
            openSpans.add(spanIdOf(ev));
        }

        @Override
        public void onWorkflowCompleted(WorkflowCompletedEvent ev) {
            calls.add("trace:workflowCompleted");
            openSpans.remove(spanIdOf(ev));
        }

        @Override
        public void onWorkflowFailed(WorkflowFailedEvent ev) {
            calls.add("trace:workflowFailed");
            openSpans.remove(spanIdOf(ev));
        }

        @Override
        public void onTaskStarted(TaskStartedEvent ev) {
            calls.add("trace:taskStarted");
            openSpans.add(spanIdOf(ev));
        }

        @Override
        public void onTaskCompleted(TaskCompletedEvent ev) {
            calls.add("trace:taskCompleted");
            openSpans.remove(spanIdOf(ev));
        }

        @Override
        public void onTaskFailed(TaskFailedEvent ev) {
            calls.add("trace:taskFailed");
            openSpans.remove(spanIdOf(ev));
        }
    }

    /**
     * Records the MDC each event is logged with.
     */
    private final class RecordingLogger implements WorkflowExecutionListener {

        final List<LogRecord> records = new CopyOnWriteArrayList<>();

        private void record(String event, WorkflowEvent ev) {
            calls.add("log:" + event);
            records.add(
                    new LogRecord(event, spanIdOf(ev), MDC.get(FlowTraceProvider.TRACE_ID), MDC.get(FlowTraceProvider.SPAN_ID),
                            MDC.get(FlowTraceProvider.SAMPLED), MDC.get("caller")));
        }

        @Override
        public void onWorkflowStarted(WorkflowStartedEvent ev) {
            record("workflowStarted", ev);
        }

        @Override
        public void onWorkflowCompleted(WorkflowCompletedEvent ev) {
            record("workflowCompleted", ev);
        }

        @Override
        public void onWorkflowFailed(WorkflowFailedEvent ev) {
            record("workflowFailed", ev);
        }

        @Override
        public void onTaskStarted(TaskStartedEvent ev) {
            record("taskStarted", ev);
        }

        @Override
        public void onTaskCompleted(TaskCompletedEvent ev) {
            record("taskCompleted", ev);
        }

        @Override
        public void onTaskFailed(TaskFailedEvent ev) {
            record("taskFailed", ev);
        }
    }

    private record LogRecord(String event, String expectedSpanId, String traceId, String spanId, String sampled,
            String caller) {
    }
}

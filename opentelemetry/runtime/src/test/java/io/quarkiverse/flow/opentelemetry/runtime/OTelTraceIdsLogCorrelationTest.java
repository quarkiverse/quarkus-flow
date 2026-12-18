package io.quarkiverse.flow.opentelemetry.runtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import io.quarkiverse.flow.internal.FlowTraceProvider;
import io.quarkiverse.flow.opentelemetry.runtime.config.FlowOTelConfig;
import io.quarkiverse.flow.tracing.FlowObservabilityListener;

/**
 * Verifies that, through {@link FlowObservabilityListener}, every lifecycle log line carries the ids of the
 * OpenTelemetry span of its event, including on the events that end that span.
 */
@DisplayName("OTel trace ids in lifecycle logs")
class OTelTraceIdsLogCorrelationTest {

    private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
    private final SdkTracerProvider tracerProvider = SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(exporter))
            .build();
    private final FlowOTelConfig config = mock(FlowOTelConfig.class);

    private OTelWorkflowExecutionListener otel;

    @BeforeEach
    void setUp() {
        SpanBuilderFactory factory = new SpanBuilderFactory();
        factory.tracer = tracerProvider.get("test");
        when(config.isEnabled()).thenReturn(true);
        otel = new OTelWorkflowExecutionListener();
        otel.spanBuilderFactory = factory;
        otel.oTelConfig = config;
    }

    @AfterEach
    void tearDown() {
        tracerProvider.close();
        MDC.clear();
    }

    @Test
    @DisplayName("log_lines_carry_the_ids_of_the_span_of_their_event")
    void log_lines_carry_the_ids_of_the_span_of_their_event() {
        RecordingLogger logger = new RecordingLogger();

        run(FlowWorkflowBuilder.workflow("log-correlation-success")
                .tasks(t -> t.set("first", s -> s.expr(Map.of("value", 1))))
                .build(), logger);

        assertThat(logger.records).extracting(LogRecord::event).containsExactly(
                "workflowStarted", "taskStarted", "taskCompleted", "workflowCompleted");
        SpanData workflowSpan = span("workflow.execute");
        SpanData taskSpan = span("task.execute");
        assertThat(logger.records).filteredOn(r -> r.event().startsWith("workflow")).hasSize(2)
                .allSatisfy(r -> assertIds(r, workflowSpan));
        assertThat(logger.records).filteredOn(r -> r.event().startsWith("task")).hasSize(2)
                .allSatisfy(r -> assertIds(r, taskSpan));
        assertThat(taskSpan.getParentSpanId()).isEqualTo(workflowSpan.getSpanId());
    }

    @Test
    @DisplayName("log_lines_carry_the_ids_of_the_span_of_their_event_on_failure")
    void log_lines_carry_the_ids_of_the_span_of_their_event_on_failure() {
        RecordingLogger logger = new RecordingLogger();
        Workflow workflow = FlowWorkflowBuilder.workflow("log-correlation-failure")
                .tasks(t -> t.raise("boom", r -> r.error(
                        e -> e.type(URI.create("http://example.com/error")).status(500))))
                .build();

        try (WorkflowApplication app = newApplication(logger)) {
            assertThatThrownBy(() -> app.workflowDefinition(workflow).instance(Map.of()).start().join());
        }

        assertThat(logger.records).extracting(LogRecord::event).contains("taskFailed", "workflowFailed");
        SpanData workflowSpan = span("workflow.execute");
        SpanData taskSpan = span("task.execute");
        assertThat(logger.records).filteredOn(r -> r.event().equals("workflowFailed")).singleElement()
                .satisfies(r -> assertIds(r, workflowSpan));
        assertThat(logger.records).filteredOn(r -> r.event().equals("taskFailed")).singleElement()
                .satisfies(r -> assertIds(r, taskSpan));
    }

    @Test
    @DisplayName("log_lines_have_no_trace_ids_when_otel_is_disabled")
    void log_lines_have_no_trace_ids_when_otel_is_disabled() {
        when(config.isEnabled()).thenReturn(false);
        RecordingLogger logger = new RecordingLogger();

        run(FlowWorkflowBuilder.workflow("log-correlation-disabled")
                .tasks(t -> t.set("first", s -> s.expr(Map.of("value", 1))))
                .build(), logger);

        assertThat(logger.records).isNotEmpty()
                .allSatisfy(r -> assertThat(r.traceId()).as(r.event()).isNull());
        assertThat(exporter.getFinishedSpanItems()).isEmpty();
    }

    private static void assertIds(LogRecord record, SpanData span) {
        assertThat(record.traceId()).as("%s traceId", record.event()).isEqualTo(span.getTraceId());
        assertThat(record.spanId()).as("%s spanId", record.event()).isEqualTo(span.getSpanId());
        assertThat(record.sampled()).as("%s sampled", record.event()).isEqualTo("true");
        String expectedParent = span.getParentSpanContext().isValid() ? span.getParentSpanId() : null;
        assertThat(record.parentId()).as("%s parentId", record.event()).isEqualTo(expectedParent);
    }

    private SpanData span(String namePrefix) {
        return exporter.getFinishedSpanItems().stream()
                .filter(s -> s.getName().startsWith(namePrefix))
                .reduce((a, b) -> {
                    throw new IllegalStateException("More than one span named " + namePrefix + "*");
                })
                .orElseThrow(() -> new IllegalStateException("No span named " + namePrefix + "* in "
                        + exporter.getFinishedSpanItems().stream().map(SpanData::getName).toList()));
    }

    private void run(Workflow workflow, RecordingLogger logger) {
        try (WorkflowApplication app = newApplication(logger)) {
            app.workflowDefinition(workflow).instance(Map.of()).start().join();
        }
    }

    private WorkflowApplication newApplication(RecordingLogger logger) {
        return WorkflowApplication.builder()
                .withListener(new FlowObservabilityListener(otel, List.of(logger)))
                .disableLifeCycleCEPublishing()
                .build();
    }

    /**
     * Stands in for the lifecycle loggers: records the trace ids in the MDC when each event is logged.
     */
    private static final class RecordingLogger implements WorkflowExecutionListener {

        final List<LogRecord> records = new CopyOnWriteArrayList<>();

        private void record(String event, WorkflowEvent ev) {
            records.add(new LogRecord(event, ev instanceof TaskEvent, MDC.get(FlowTraceProvider.TRACE_ID),
                    MDC.get(FlowTraceProvider.SPAN_ID), MDC.get(FlowTraceProvider.SAMPLED),
                    MDC.get(FlowTraceProvider.PARENT_ID)));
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

    private record LogRecord(String event, boolean task, String traceId, String spanId, String sampled,
            String parentId) {
    }
}

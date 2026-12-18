package io.quarkiverse.flow.structuredlogging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.lifecycle.TaskCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskStartedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowStartedEvent;
import io.quarkiverse.flow.config.FlowStructuredLoggingConfig;
import io.quarkiverse.flow.config.TimestampFormat;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import io.quarkiverse.flow.internal.FlowTraceProvider;
import io.quarkiverse.flow.tracing.FlowObservabilityListener;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@DisplayName("EventFormatter trace ids")
class EventFormatterTraceIdsTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private EventFormatter formatter;

    @BeforeEach
    void setUp() {
        FlowStructuredLoggingConfig config = mock(FlowStructuredLoggingConfig.class);
        when(config.timestampFormat()).thenReturn(TimestampFormat.ISO8601);
        when(config.payloadMaxSize()).thenReturn(10240);
        when(config.truncatePreviewSize()).thenReturn(1024);
        when(config.stackTraceMaxLines()).thenReturn(5);
        formatter = new EventFormatter(config, MAPPER);
    }

    @Test
    @DisplayName("events_carry_the_trace_ids_of_their_span")
    void events_carry_the_trace_ids_of_their_span() {
        FormattingListener logger = new FormattingListener(formatter);
        FlowTraceProvider tracing = event -> Optional
                .of(new FlowTraceProvider.TraceIds("trace-1", spanIdOf(event), true, "parent-1"));

        run(new FlowObservabilityListener(tracing, List.of(logger)));

        assertThat(logger.events).hasSize(4).allSatisfy(json -> assertThat(json)
                .containsEntry(FlowTraceProvider.TRACE_ID, "trace-1")
                .containsEntry(FlowTraceProvider.SAMPLED, true)
                .containsEntry(FlowTraceProvider.PARENT_ID, "parent-1")
                .containsKey(FlowTraceProvider.SPAN_ID));
        assertThat(logger.events).extracting(json -> json.get(FlowTraceProvider.SPAN_ID))
                .containsExactly("workflow", "task:do/0/first", "task:do/0/first", "workflow");
    }

    @Test
    @DisplayName("events_have_no_trace_ids_without_tracing")
    void events_have_no_trace_ids_without_tracing() {
        FormattingListener logger = new FormattingListener(formatter);

        run(new FlowObservabilityListener(null, List.of(logger)));

        assertThat(logger.events).hasSize(4).allSatisfy(json -> assertThat(json)
                .doesNotContainKeys(FlowTraceProvider.TRACE_ID, FlowTraceProvider.SPAN_ID, FlowTraceProvider.SAMPLED,
                        FlowTraceProvider.PARENT_ID));
    }

    private static String spanIdOf(WorkflowEvent event) {
        return event instanceof TaskEvent task ? "task:" + task.taskContext().position().jsonPointer() : "workflow";
    }

    private static void run(WorkflowExecutionListener listener) {
        Workflow workflow = FlowWorkflowBuilder.workflow("structured-logging-trace-ids")
                .tasks(t -> t.set("first", s -> s.expr(Map.of("done", true))))
                .build();
        try (WorkflowApplication app = WorkflowApplication.builder()
                .withListener(listener)
                .disableLifeCycleCEPublishing()
                .build()) {
            app.workflowDefinition(workflow).instance(Map.of()).start().join();
        }
    }

    private static final class FormattingListener implements WorkflowExecutionListener {

        private final EventFormatter formatter;
        private final List<Map<String, Object>> events = new CopyOnWriteArrayList<>();

        FormattingListener(EventFormatter formatter) {
            this.formatter = formatter;
        }

        @Override
        public void onWorkflowStarted(WorkflowStartedEvent event) {
            add(formatter.formatWorkflowStarted(event));
        }

        @Override
        public void onWorkflowCompleted(WorkflowCompletedEvent event) {
            add(formatter.formatWorkflowCompleted(event));
        }

        @Override
        public void onTaskStarted(TaskStartedEvent event) {
            add(formatter.formatTaskStarted(event));
        }

        @Override
        public void onTaskCompleted(TaskCompletedEvent event) {
            add(formatter.formatTaskCompleted(event));
        }

        private void add(String json) {
            events.add(MAPPER.readValue(json, new TypeReference<>() {
            }));
        }
    }
}

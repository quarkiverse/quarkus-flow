package io.quarkiverse.flow.structuredlogging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.LifecycleEvents;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.lifecycle.TaskCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskStartedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import io.quarkiverse.flow.config.FlowStructuredLoggingConfig;
import io.quarkiverse.flow.config.TimestampFormat;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifies that every task structured logging event carries the {@code workflowNamespace}, so the Data Index can
 * filter task executions by namespace (see quarkiverse/quarkus-flow#1258).
 */
class EventFormatterWorkflowNamespaceTest {

    private static final String NAMESPACE = "team-a";
    private static final String WORKFLOW_NAMESPACE = "workflowNamespace";
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    private EventFormatter formatter;

    @BeforeEach
    void setUp() {
        FlowStructuredLoggingConfig config = mock(FlowStructuredLoggingConfig.class);
        when(config.timestampFormat()).thenReturn(TimestampFormat.ISO8601);
        when(config.includeWorkflowPayloads()).thenReturn(false);
        when(config.includeTaskPayloads()).thenReturn(false);
        when(config.includeErrorContext()).thenReturn(true);
        when(config.payloadMaxSize()).thenReturn(10240);
        when(config.truncatePreviewSize()).thenReturn(1024);
        when(config.stackTraceMaxLines()).thenReturn(5);
        formatter = new EventFormatter(config, MAPPER);
    }

    @Test
    @DisplayName("test_task_events_include_workflow_namespace")
    void test_task_events_include_workflow_namespace() {
        TaskFormattingListener listener = new TaskFormattingListener(formatter);
        Workflow workflow = FlowWorkflowBuilder.workflow("structured-logging-namespace", NAMESPACE)
                .tasks(t -> t.set("setValue", s -> s.expr(Map.of("done", true))))
                .build();

        try (WorkflowApplication app = newApplication(listener)) {
            app.workflowDefinition(workflow).instance(Map.of()).start().join();
        }

        assertThat(listener.eventTypes()).contains(LifecycleEvents.TASK_STARTED, LifecycleEvents.TASK_COMPLETED);
        assertThat(listener.events)
                .allSatisfy(event -> assertThat(event)
                        .as("structured logging event %s", event.get("eventType"))
                        .containsEntry(WORKFLOW_NAMESPACE, NAMESPACE));
    }

    @Test
    @DisplayName("test_task_faulted_event_includes_workflow_namespace")
    void test_task_faulted_event_includes_workflow_namespace() {
        TaskFormattingListener listener = new TaskFormattingListener(formatter);
        Workflow workflow = FlowWorkflowBuilder.workflow("structured-logging-namespace-faulted", NAMESPACE)
                .tasks(t -> t.raise("raiseError", r -> r.error(
                        e -> e.type(URI.create("http://example.com/error")).status(500))))
                .build();

        try (WorkflowApplication app = newApplication(listener)) {
            assertThatThrownBy(() -> app.workflowDefinition(workflow).instance(Map.of()).start().join());
        }

        assertThat(listener.eventTypes()).contains(LifecycleEvents.TASK_FAULTED);
        assertThat(listener.events)
                .allSatisfy(event -> assertThat(event)
                        .as("structured logging event %s", event.get("eventType"))
                        .containsEntry(WORKFLOW_NAMESPACE, NAMESPACE));
    }

    private static WorkflowApplication newApplication(WorkflowExecutionListener listener) {
        return WorkflowApplication.builder()
                .withListener(listener)
                .disableLifeCycleCEPublishing()
                .build();
    }

    /**
     * Formats real engine task events with {@link EventFormatter}, like {@link StructuredLoggingListener} does.
     */
    private static final class TaskFormattingListener implements WorkflowExecutionListener {

        private final EventFormatter formatter;
        private final List<Map<String, Object>> events = new CopyOnWriteArrayList<>();

        TaskFormattingListener(EventFormatter formatter) {
            this.formatter = formatter;
        }

        @Override
        public void onTaskStarted(TaskStartedEvent event) {
            add(formatter.formatTaskStarted(event));
        }

        @Override
        public void onTaskCompleted(TaskCompletedEvent event) {
            add(formatter.formatTaskCompleted(event));
        }

        @Override
        public void onTaskFailed(TaskFailedEvent event) {
            add(formatter.formatTaskFailed(event));
        }

        List<String> eventTypes() {
            return events.stream().map(e -> String.valueOf(e.get("eventType"))).toList();
        }

        private void add(String json) {
            events.add(MAPPER.readValue(json, new TypeReference<>() {
            }));
        }
    }
}

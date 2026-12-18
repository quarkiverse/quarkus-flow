package io.quarkiverse.flow.structuredlogging;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.slf4j.MDC;

import cloud.openworkflow.sdk.impl.LifecycleEvents;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionData;
import cloud.openworkflow.sdk.impl.WorkflowError;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import cloud.openworkflow.sdk.impl.lifecycle.TaskCancelledEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskResumedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskRetriedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskStartedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskSuspendedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCancelledEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowResumedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowStartedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowStatusEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowSuspendedEvent;
import io.quarkiverse.flow.config.FlowStructuredLoggingConfig;
import io.quarkiverse.flow.config.TimestampFormat;
import io.quarkiverse.flow.internal.FlowTraceProvider;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

/**
 * Formats workflow lifecycle events as structured JSON logs.
 */
public class EventFormatter {

    // Task status constants (no TaskStatus enum in SDK, so we define them)
    private static final String TASK_STATUS_RUNNING = "RUNNING";
    private static final String TASK_STATUS_COMPLETED = "COMPLETED";
    private static final String TASK_STATUS_FAILED = "FAILED";
    private static final String TASK_STATUS_CANCELLED = "CANCELLED";
    private static final String TASK_STATUS_SUSPENDED = "SUSPENDED";

    // JSON field name constants
    private static final String FIELD_EVENT_TYPE = "eventType";
    private static final String FIELD_TIMESTAMP = "timestamp";
    private static final String FIELD_INSTANCE_ID = "instanceId";
    private static final String FIELD_WORKFLOW_APPLICATION_ID = "workflowApplicationId";
    private static final String FIELD_TASK_EXECUTION_ID = "taskExecutionId";
    private static final String FIELD_TASK_NAME = "taskName";
    private static final String FIELD_TASK_POSITION = "taskPosition";
    private static final String FIELD_STATUS = "status";
    private static final String FIELD_START_TIME = "startTime";
    private static final String FIELD_END_TIME = "endTime";
    private static final String FIELD_LAST_UPDATE_TIME = "lastUpdateTime";
    private static final String FIELD_INPUT = "input";
    private static final String FIELD_OUTPUT = "output";
    // See https://github.com/open-workflow-specification/specification/blob/main/dsl-reference.md#properties-53
    private static final String FIELD_ERROR = "error";
    private static final String FIELD_WORKFLOW_NAMESPACE = "workflowNamespace";
    private static final String FIELD_WORKFLOW_NAME = "workflowName";
    private static final String FIELD_WORKFLOW_VERSION = "workflowVersion";
    private static final String FIELD_TRUNCATED = "__truncated__";
    private static final String FIELD_ORIGINAL_SIZE = "__originalSize__";
    private static final String FIELD_PREVIEW = "__preview__";

    private final FlowStructuredLoggingConfig config;
    private final ObjectMapper objectMapper;

    private final DateTimeFormatter customDateFormat;

    public EventFormatter(FlowStructuredLoggingConfig config, ObjectMapper objectMapper) {
        this.config = config;
        this.objectMapper = objectMapper;

        // Validate custom pattern if CUSTOM format is selected
        customDateFormat = config.timestampFormat() == TimestampFormat.CUSTOM
                ? config.timestampPattern().map(pattern -> {
                    try {
                        return DateTimeFormatter.ofPattern(pattern);
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException(
                                "Invalid timestamp pattern '" + config.timestampPattern().get() + "': " + e.getMessage(),
                                e);
                    }
                }).orElseThrow(
                        () -> new IllegalArgumentException(
                                "quarkus.flow.structured-logging.timestamp-pattern must be set when timestamp-format is 'custom'"))
                : null;
    }

    // Workflow Instance Events

    public String formatWorkflowStarted(WorkflowStartedEvent event) {
        Map<String, Object> json = baseWorkflowEvent(LifecycleEvents.WORKFLOW_STARTED, event);
        WorkflowDefinitionData definition = event.workflowContext().definition();

        json.put(FIELD_WORKFLOW_NAMESPACE, definition.workflow().getDocument().getNamespace());
        json.put(FIELD_WORKFLOW_NAME, definition.workflow().getDocument().getName());
        json.put(FIELD_WORKFLOW_VERSION, definition.workflow().getDocument().getVersion());
        json.put(FIELD_STATUS, WorkflowStatus.RUNNING.name());
        json.put(FIELD_START_TIME, formatTimestamp(event.eventDate()));

        if (config.includeWorkflowPayloads()) {
            Object input = event.workflowContext().instanceData().input();
            json.put(FIELD_INPUT, handlePayload(input));
        }

        return toJson(json);
    }

    public String formatWorkflowCompleted(WorkflowCompletedEvent event) {
        Map<String, Object> json = baseWorkflowEvent(LifecycleEvents.WORKFLOW_COMPLETED, event);
        json.put(FIELD_STATUS, WorkflowStatus.COMPLETED.name());
        json.put(FIELD_END_TIME, formatTimestamp(event.eventDate()));

        if (config.includeWorkflowPayloads())
            json.put(FIELD_OUTPUT, handlePayload(event.output()));

        return toJson(json);
    }

    public String formatWorkflowFailed(WorkflowFailedEvent event) {
        Map<String, Object> json = baseWorkflowEvent(LifecycleEvents.WORKFLOW_FAULTED, event);
        json.put(FIELD_STATUS, WorkflowStatus.FAULTED.name());
        json.put(FIELD_END_TIME, formatTimestamp(event.eventDate()));

        if (config.includeErrorContext()) {
            json.put(FIELD_ERROR, truncateError(WorkflowError.error(event)));
            // Include workflow input for debugging context
            Object input = event.workflowContext().instanceData().input();
            json.put(FIELD_INPUT, handlePayload(input));
        }
        return toJson(json);
    }

    public String formatWorkflowCancelled(WorkflowCancelledEvent event) {
        Map<String, Object> json = baseWorkflowEvent(LifecycleEvents.WORKFLOW_CANCELLED, event);
        json.put(FIELD_STATUS, WorkflowStatus.CANCELLED.name());
        json.put(FIELD_END_TIME, formatTimestamp(event.eventDate()));
        return toJson(json);
    }

    public String formatWorkflowSuspended(WorkflowSuspendedEvent event) {
        Map<String, Object> json = baseWorkflowEvent(LifecycleEvents.WORKFLOW_SUSPENDED, event);
        json.put(FIELD_STATUS, WorkflowStatus.SUSPENDED.name());
        return toJson(json);
    }

    public String formatWorkflowResumed(WorkflowResumedEvent event) {
        Map<String, Object> json = baseWorkflowEvent(LifecycleEvents.WORKFLOW_RESUMED, event);
        json.put(FIELD_STATUS, WorkflowStatus.RUNNING.name());
        return toJson(json);
    }

    public String formatWorkflowStatusChanged(WorkflowStatusEvent event) {
        Map<String, Object> json = baseWorkflowEvent(LifecycleEvents.WORKFLOW_STATUS_CHANGED, event);
        json.put(FIELD_STATUS, event.workflowContext().instanceData().status().name());
        json.put(FIELD_LAST_UPDATE_TIME, formatTimestamp(event.eventDate()));
        return toJson(json);
    }

    // Task Events

    public String formatTaskStarted(TaskStartedEvent event) {
        Map<String, Object> json = baseTaskEvent(LifecycleEvents.TASK_STARTED, event);
        json.put(FIELD_STATUS, TASK_STATUS_RUNNING);
        json.put(FIELD_START_TIME, formatTimestamp(event.eventDate()));

        if (config.includeTaskPayloads()) {
            Object input = event.taskContext().input();
            json.put(FIELD_INPUT, handlePayload(input));
        }

        return toJson(json);
    }

    public String formatTaskCompleted(TaskCompletedEvent event) {
        Map<String, Object> json = baseTaskEvent(LifecycleEvents.TASK_COMPLETED, event);
        json.put(FIELD_STATUS, TASK_STATUS_COMPLETED);
        json.put(FIELD_END_TIME, formatTimestamp(event.eventDate()));

        if (config.includeTaskPayloads()) {
            Object output = event.taskContext().output();
            json.put(FIELD_OUTPUT, handlePayload(output));
        }

        return toJson(json);
    }

    public String formatTaskFailed(TaskFailedEvent event) {
        Map<String, Object> json = baseTaskEvent(LifecycleEvents.TASK_FAULTED, event);
        json.put(FIELD_STATUS, TASK_STATUS_FAILED);
        json.put(FIELD_END_TIME, formatTimestamp(event.eventDate()));

        if (config.includeErrorContext()) {
            json.put(FIELD_ERROR, truncateError(WorkflowError.error(event)));

            // Always include input on failures
            Object input = event.taskContext().input();
            json.put(FIELD_INPUT, handlePayload(input));
        }

        return toJson(json);
    }

    public String formatTaskCancelled(TaskCancelledEvent event) {
        Map<String, Object> json = baseTaskEvent(LifecycleEvents.TASK_CANCELLED, event);
        json.put(FIELD_STATUS, TASK_STATUS_CANCELLED);
        json.put(FIELD_END_TIME, formatTimestamp(event.eventDate()));
        return toJson(json);
    }

    public String formatTaskSuspended(TaskSuspendedEvent event) {
        Map<String, Object> json = baseTaskEvent(LifecycleEvents.TASK_SUSPENDED, event);
        json.put(FIELD_STATUS, TASK_STATUS_SUSPENDED);
        return toJson(json);
    }

    public String formatTaskResumed(TaskResumedEvent event) {
        Map<String, Object> json = baseTaskEvent(LifecycleEvents.TASK_RESUMED, event);
        json.put(FIELD_STATUS, TASK_STATUS_RUNNING);
        return toJson(json);
    }

    public String formatTaskRetried(TaskRetriedEvent event) {
        Map<String, Object> json = baseTaskEvent(LifecycleEvents.TASK_RETRIED, event);
        // Note: retry count not available in event, would need to track separately
        return toJson(json);
    }

    // Helper Methods

    private Map<String, Object> baseWorkflowEvent(String filterKey, WorkflowEvent event) {
        Map<String, Object> json = new HashMap<>();
        // Use official CloudEvent type from Open Workflow specification
        json.put(FIELD_EVENT_TYPE, filterKey);
        json.put(FIELD_TIMESTAMP, formatTimestamp(event.eventDate()));
        json.put(FIELD_INSTANCE_ID, event.workflowContext().instanceData().id());
        json.put(FIELD_WORKFLOW_APPLICATION_ID, event.workflowContext().definition().application().id());
        putTraceIds(json);
        return json;
    }

    private static void putTraceIds(Map<String, Object> json) {
        String traceId = MDC.get(FlowTraceProvider.TRACE_ID);
        if (traceId == null) {
            return;
        }
        json.put(FlowTraceProvider.TRACE_ID, traceId);
        json.put(FlowTraceProvider.SPAN_ID, MDC.get(FlowTraceProvider.SPAN_ID));
        json.put(FlowTraceProvider.SAMPLED, Boolean.parseBoolean(MDC.get(FlowTraceProvider.SAMPLED)));
        String parentId = MDC.get(FlowTraceProvider.PARENT_ID);
        if (parentId != null) {
            json.put(FlowTraceProvider.PARENT_ID, parentId);
        }
    }

    private Map<String, Object> baseTaskEvent(String filterKey, TaskEvent event) {
        Map<String, Object> json = baseWorkflowEvent(filterKey, event);
        json.put(FIELD_TASK_EXECUTION_ID, generateTaskExecutionId(event));
        json.put(FIELD_TASK_NAME, event.taskContext().taskName());
        json.put(FIELD_TASK_POSITION, event.taskContext().position().jsonPointer());
        // Note: taskType inference would require parsing the workflow definition
        // For now, omit it or add in future enhancement
        return json;
    }

    private String generateTaskExecutionId(TaskEvent event) {
        // Generate deterministic ID based on instance + task position + timestamp
        String composite = event.workflowContext().instanceData().id() +
                ":" + event.taskContext().position().jsonPointer() +
                ":" + event.eventDate().toInstant().toEpochMilli();
        return UUID.nameUUIDFromBytes(composite.getBytes()).toString();
    }

    private Object formatTimestamp(OffsetDateTime timestamp) {
        return timestamp == null ? null : switch (config.timestampFormat()) {
            case EPOCH_SECONDS -> {
                Instant instant = timestamp.toInstant();
                yield instant.getEpochSecond() + (instant.getNano() / 1_000_000_000.0);
            }
            case EPOCH_MILLIS -> timestamp.toInstant().toEpochMilli();
            case EPOCH_NANOS -> {
                Instant inst = timestamp.toInstant();
                yield inst.getEpochSecond() * 1_000_000_000L + inst.getNano();
            }
            // customDateFormat not null when timestamp format is custom has been already checked in constructor
            case CUSTOM -> timestamp.format(customDateFormat);
            default -> timestamp.toString();
        };
    }

    private Object handlePayload(Object payload) {
        if (payload == null) {
            return null;
        }

        try {
            String json = objectMapper.writeValueAsString(payload);
            int size = json.getBytes().length;

            if (size <= config.payloadMaxSize()) {
                // Return as-is (will be serialized again, but keeps type info)
                return payload;
            } else {
                // Truncate
                return truncatePayload(json, size);
            }
        } catch (JacksonException e) {
            // Fallback to toString if serialization fails
            String str = payload.toString();
            if (str.length() > config.payloadMaxSize()) {
                return truncatePayload(str, str.length());
            }
            return str;
        }
    }

    private WorkflowError truncateError(WorkflowError error) {
        String detail = error.detail();
        if (detail != null && !detail.isBlank()) {
            // Split by standard or carriage-return newlines
            String[] lines = detail.split("\r?\n");
            if (lines.length > config.stackTraceMaxLines()) {
                StringBuilder truncated = new StringBuilder();
                for (int i = 0; i < config.stackTraceMaxLines(); i++) {
                    truncated.append(lines[i]).append("\n");
                }
                return new WorkflowError(error.type(), error.status(), error.instance(), error.title(), truncated.toString());
            }
        }
        return error;
    }

    private Map<String, Object> truncatePayload(String json, int originalSize) {
        Map<String, Object> truncated = new HashMap<>();
        truncated.put(FIELD_TRUNCATED, true);
        truncated.put(FIELD_ORIGINAL_SIZE, originalSize);

        int previewSize = Math.min(config.truncatePreviewSize(), json.length());
        truncated.put(FIELD_PREVIEW, json.substring(0, previewSize));

        return truncated;
    }

    private String toJson(Map<String, Object> map) {
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JacksonException e) {
            // Fallback to simple string representation
            return "{\"error\":\"Failed to serialize event: " + e.getMessage() + "\"}";
        }
    }
}

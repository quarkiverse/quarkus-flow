package io.quarkiverse.flow.devui;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import cloud.openworkflow.sdk.impl.model.jackson.JacksonModelFactory;
import io.quarkiverse.flow.devui.FlowInstance.LifecycleEventSummary;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ValueDeserializer;

/**
 * Custom Jackson deserializer for FlowInstance.
 * Deserializes FlowInstance directly without creating intermediate data structures.
 */
public class FlowInstanceDeserializer extends ValueDeserializer<FlowInstance> {

    private static final JacksonModelFactory modelFactory = new JacksonModelFactory();

    @Override
    public FlowInstance deserialize(JsonParser jp, DeserializationContext context) {
        JsonNode node = context.readTree(jp);

        String instanceId = node.get("instanceId").asString();
        String workflowNamespace = node.get("workflowNamespace").asString();
        String workflowName = node.get("workflowName").asString();
        String workflowVersion = node.get("workflowVersion").asString();
        WorkflowStatus status = WorkflowStatus.valueOf(node.get("status").asString());
        Instant startTime = Instant.ofEpochMilli(node.get("startTime").asLong());
        WorkflowModel input = readWorkflowModel(node.get("input"));

        FlowInstance instance = new FlowInstance(
                instanceId,
                workflowNamespace,
                workflowName,
                workflowVersion,
                status,
                startTime,
                input);

        // Restore mutable state
        JsonNode endTimeNode = node.get("endTime");
        if (endTimeNode != null && !endTimeNode.isNull()) {
            Instant endTime = Instant.ofEpochMilli(endTimeNode.asLong());
            WorkflowModel output = readWorkflowModel(node.get("output"));
            instance.recordCompletion(endTime, output);
        }

        // Restore history events (excluding the initial "workflow.started" event already added by constructor)
        JsonNode historyNode = node.get("history");
        if (historyNode != null && historyNode.isArray()) {
            List<LifecycleEventSummary> events = new ArrayList<>();
            for (JsonNode eventNode : historyNode) {
                String type = eventNode.get("type").asString();
                String taskName = eventNode.has("taskName") && !eventNode.get("taskName").isNull()
                        ? eventNode.get("taskName").asString()
                        : null;
                Instant timestamp = Instant.ofEpochMilli(eventNode.get("timestamp").asLong());
                String details = eventNode.has("details") && !eventNode.get("details").isNull()
                        ? eventNode.get("details").asString()
                        : null;
                events.add(new LifecycleEventSummary(type, taskName, timestamp, details));
            }

            // Skip first event as it's added by FlowInstance constructor
            events.stream()
                    .skip(1)
                    .forEach(event -> restoreHistoryEvent(instance, event));
        }

        return instance;
    }

    private void restoreHistoryEvent(FlowInstance instance, LifecycleEventSummary event) {
        String eventType = event.type();
        switch (eventType) {
            case "task.failed" -> instance.recordTaskFailure(event.taskName(), event.timestamp(),
                    event.details() != null ? new RuntimeException(event.details()) : null);
            case "workflow.failed" -> instance.recordFailure(event.timestamp(),
                    event.details() != null ? new RuntimeException(event.details()) : null);
            case "workflow.cancelled" -> instance.recordCancellation(event.timestamp());
            case "workflow.suspended" -> instance.recordSuspension(event.timestamp());
            case "workflow.resumed" -> instance.recordResumption(event.timestamp());
            case "workflow.status.changed" -> instance.recordStatusChange(event.details(), event.timestamp());
            default -> instance.recordTaskEvent(eventType, event.taskName(), event.timestamp());
        }
    }

    private WorkflowModel readWorkflowModel(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        return modelFactory.fromAny(node);
    }

}

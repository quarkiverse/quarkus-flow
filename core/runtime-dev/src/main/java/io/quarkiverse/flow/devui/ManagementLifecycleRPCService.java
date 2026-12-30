package io.quarkiverse.flow.devui;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import io.quarkus.runtime.annotations.JsonRpcDescription;
import io.smallrye.mutiny.Multi;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import tools.jackson.databind.ObjectMapper;

@ApplicationScoped
public class ManagementLifecycleRPCService {

    private static final int MAX_PAGE_SIZE = 1000;
    private static final Duration CHANGES_WINDOW = Duration.ofMillis(200);
    private final WorkflowInstanceStore store;
    private final ObjectMapper objectMapper;

    public ManagementLifecycleRPCService(WorkflowInstanceStore store, ObjectMapper objectMapper) {
        this.store = store;
        this.objectMapper = objectMapper;
    }

    @JsonRpcDescription("Get all workflow instances with pagination and sorting")
    public JsonArray listAllWorkflowInstances(
            @JsonRpcDescription("Page number (0-based)") Integer page,
            @JsonRpcDescription("Page size") Integer size,
            @JsonRpcDescription("Sort order") String sort) {
        Integer finalPage = validatePage(page);
        Integer finalSize = validateSize(size);
        String finalSort = Optional.ofNullable(sort).orElse(WorkflowInstanceStore.Sort.START_TIME_ASC.name());
        WorkflowInstanceStore.Sort sortEnum = parseSortOrder(finalSort);
        List<FlowInstance> flowInstances = store.listAll(finalPage, finalSize, sortEnum);
        String json = objectMapper.writeValueAsString(flowInstances);
        return new JsonArray(json);
    }

    @JsonRpcDescription("Find workflow instance by workflow ID")
    public JsonObject findByWorkflowInstanceId(
            @JsonRpcDescription("Workflow instance ID") String instanceId) {
        FlowInstance flowInstance = store.findByInstanceId(Objects.requireNonNull(instanceId, "instanceId must not be null"));
        String json = objectMapper.writeValueAsString(flowInstance);
        return new JsonObject(json);
    }

    @JsonRpcDescription("List the instances of a workflow, the most recently started first, without their payloads")
    public JsonArray listWorkflowInstances(
            @JsonRpcDescription("Workflow's id") WorkflowDefinitionId id) {
        List<InstanceSummary> instances = store.findByWorkflow(Objects.requireNonNull(id, "id must not be null")).stream()
                .map(InstanceSummary::of)
                .toList();
        return new JsonArray(objectMapper.writeValueAsString(instances));
    }

    @JsonRpcDescription("List the instances of all workflows, the most recently started first, without their payloads")
    public JsonArray listInstanceSummaries() {
        List<InstanceSummary> instances = store.listAll(0, Integer.MAX_VALUE, WorkflowInstanceStore.Sort.START_TIME_DESC)
                .stream()
                .map(InstanceSummary::of)
                .toList();
        return new JsonArray(objectMapper.writeValueAsString(instances));
    }

    @JsonRpcDescription("Get the task runs of a workflow instance in display order")
    public JsonArray getTaskRuns(
            @JsonRpcDescription("Workflow instance ID") String instanceId) {
        FlowInstance flowInstance = store.findByInstanceId(Objects.requireNonNull(instanceId, "instanceId must not be null"));
        List<TaskRun> taskRuns = flowInstance == null ? List.of() : flowInstance.getTaskRuns();
        return new JsonArray(objectMapper.writeValueAsString(taskRuns));
    }

    @JsonRpcDescription("Stream the IDs of the workflow instances that change")
    public Multi<JsonArray> streamInstanceChanges() {
        return store.changes()
                .group().intoLists().every(CHANGES_WINDOW)
                .select().where(ids -> !ids.isEmpty())
                .map(ids -> new JsonArray(ids.stream().distinct().toList()));
    }

    @JsonRpcDescription("Find workflow instances by status")
    public JsonArray findByStatus(
            @JsonRpcDescription("Status") String status,
            @JsonRpcDescription("Page number (0-based)") Integer page,
            @JsonRpcDescription("Page size") Integer size) {
        Objects.requireNonNull(status, "status must not be null");
        Integer finalPage = validatePage(page);
        Integer finalSize = validateSize(size);
        WorkflowStatus workflowStatus = parseWorkflowStatus(status);
        String json = objectMapper.writeValueAsString(store.findByStatus(workflowStatus, finalPage, finalSize));
        return new JsonArray(json);
    }

    private WorkflowStatus parseWorkflowStatus(String status) {
        try {
            return WorkflowStatus.valueOf(status.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid status: " + status);
        }
    }

    private WorkflowInstanceStore.Sort parseSortOrder(String sort) {
        if (sort == null || sort.isEmpty()) {
            return WorkflowInstanceStore.Sort.LAST_UPDATE_DESC;
        }
        try {
            return WorkflowInstanceStore.Sort.valueOf(sort.toUpperCase());
        } catch (IllegalArgumentException e) {
            return WorkflowInstanceStore.Sort.LAST_UPDATE_DESC;
        }
    }

    private static Integer validatePage(Integer page) {
        if (page == null || page < 0) {
            return 0;
        }
        return page;
    }

    private static Integer validateSize(Integer size) {
        if (size == null || size < 0) {
            return 10;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }

    /**
     * @param startTime in epoch milliseconds
     * @param endTime in epoch milliseconds, or {@code null} while the instance has not ended
     */
    public record InstanceSummary(String instanceId, WorkflowDefinitionId workflowId, WorkflowStatus status, Long startTime,
            Long endTime) {

        static InstanceSummary of(FlowInstance instance) {
            return new InstanceSummary(instance.getInstanceId(), instance.getWorkflowId(), instance.getStatus(),
                    epochMillis(instance.getStartTime()), epochMillis(instance.getEndTime()));
        }

        private static Long epochMillis(Instant instant) {
            return instant == null ? null : instant.toEpochMilli();
        }
    }
}

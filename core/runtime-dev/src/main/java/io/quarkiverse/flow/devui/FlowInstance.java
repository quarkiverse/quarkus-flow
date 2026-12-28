package io.quarkiverse.flow.devui;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.UnaryOperator;

import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import tools.jackson.databind.JsonNode;

public final class FlowInstance {

    private final String instanceId;
    private final String workflowNamespace;
    private final String workflowName;
    private final String workflowVersion;
    private final Instant startTime;
    private final JsonNode input;
    private WorkflowStatus status;
    private Instant lastUpdateTime;
    private Instant endTime;
    private String errorCode;
    private String errorMessage;
    private JsonNode output;
    private final List<LifecycleEventSummary> history;
    private final Map<String, TaskRun> taskRuns = new LinkedHashMap<>();

    public FlowInstance(
            String instanceId,
            String workflowNamespace,
            String workflowName,
            String workflowVersion,
            WorkflowStatus status,
            Instant startTime,
            JsonNode input) {
        this.instanceId = Objects.requireNonNull(instanceId, "instanceId is required");
        this.workflowNamespace = Objects.requireNonNull(workflowNamespace, "workflowNamespace is required");
        this.workflowName = Objects.requireNonNull(workflowName, "workflowName is required");
        this.workflowVersion = Objects.requireNonNull(workflowVersion, "workflowVersion is required");
        this.status = status;
        this.startTime = startTime;
        this.lastUpdateTime = startTime;
        this.input = input;
        this.history = new CopyOnWriteArrayList<>();
        this.history.add(new LifecycleEventSummary("workflow.started", null, startTime, null));
    }

    public void recordTaskFailure(String taskName, Instant timestamp, Throwable cause) {
        String errorMsg = cause != null ? cause.getMessage() : null;
        this.lastUpdateTime = timestamp;
        if (cause != null) {
            this.errorCode = cause.getClass().getSimpleName();
            this.errorMessage = errorMsg != null ? truncate(errorMsg) : null;
        }
        this.history.add(new LifecycleEventSummary("task.failed", taskName, timestamp, errorMsg));
    }

    public void recordCompletion(Instant timestamp, JsonNode output) {
        this.status = WorkflowStatus.COMPLETED;
        this.lastUpdateTime = timestamp;
        this.endTime = timestamp;
        this.output = output;
        this.errorCode = null;
        this.errorMessage = null;
        closeTaskRuns(WorkflowStatus.CANCELLED, timestamp);
        this.history.add(new LifecycleEventSummary("workflow.completed", null, timestamp, null));
    }

    public void recordFailure(Instant timestamp, Throwable cause) {
        String errorMsg = cause != null ? cause.getMessage() : null;
        this.status = WorkflowStatus.FAULTED;
        this.lastUpdateTime = timestamp;
        this.endTime = timestamp;
        if (cause != null) {
            this.errorCode = cause.getClass().getSimpleName();
            this.errorMessage = errorMsg != null ? truncate(errorMsg) : null;
        }
        closeTaskRuns(WorkflowStatus.FAULTED, timestamp);
        this.history.add(new LifecycleEventSummary("workflow.failed", null, timestamp, errorMsg));
    }

    public void recordCancellation(Instant timestamp) {
        this.status = WorkflowStatus.CANCELLED;
        this.lastUpdateTime = timestamp;
        this.endTime = timestamp;
        closeTaskRuns(WorkflowStatus.CANCELLED, timestamp);
        this.history.add(new LifecycleEventSummary("workflow.cancelled", null, timestamp, null));
    }

    public void recordSuspension(Instant timestamp) {
        this.status = WorkflowStatus.SUSPENDED;
        this.lastUpdateTime = timestamp;
        this.history.add(new LifecycleEventSummary("workflow.suspended", null, timestamp, null));
    }

    public void recordResumption(Instant timestamp) {
        this.status = WorkflowStatus.RUNNING;
        this.lastUpdateTime = timestamp;
        this.history.add(new LifecycleEventSummary("workflow.resumed", null, timestamp, null));
    }

    public void recordStatusChange(String details, Instant timestamp) {
        this.lastUpdateTime = timestamp;
        this.history.add(new LifecycleEventSummary("workflow.status.changed", null, timestamp, details));
    }

    public void recordTaskEvent(String eventType, String taskName, Instant timestamp) {
        this.lastUpdateTime = timestamp;
        this.history.add(new LifecycleEventSummary(eventType, taskName, timestamp, null));
    }

    public void startTaskRun(TaskRun run) {
        synchronized (taskRuns) {
            taskRuns.put(run.id(), run);
        }
    }

    /**
     * Ends a task run. Does nothing when the run is unknown or has already ended.
     */
    public void endTaskRun(String id, UnaryOperator<TaskRun> end) {
        synchronized (taskRuns) {
            taskRuns.computeIfPresent(id, (key, run) -> run.endTime() == null ? end.apply(run) : run);
        }
    }

    /**
     * Returns the task runs in display order: each run is followed by the runs it contains, siblings by start.
     */
    public List<TaskRun> getTaskRuns() {
        List<TaskRun> topLevel = new ArrayList<>();
        Map<String, List<TaskRun>> children = new HashMap<>();
        synchronized (taskRuns) {
            for (TaskRun run : taskRuns.values()) {
                if (run.parentId() != null && taskRuns.containsKey(run.parentId())) {
                    children.computeIfAbsent(run.parentId(), key -> new ArrayList<>()).add(run);
                } else {
                    topLevel.add(run);
                }
            }
        }
        List<TaskRun> ordered = new ArrayList<>();
        topLevel.forEach(run -> addWithChildren(run, children, ordered));
        return Collections.unmodifiableList(ordered);
    }

    private static void addWithChildren(TaskRun run, Map<String, List<TaskRun>> children, List<TaskRun> ordered) {
        ordered.add(run);
        children.getOrDefault(run.id(), List.of()).forEach(child -> addWithChildren(child, children, ordered));
    }

    private void closeTaskRuns(WorkflowStatus status, Instant timestamp) {
        synchronized (taskRuns) {
            taskRuns.replaceAll((id, run) -> run.endTime() == null ? run.closed(status, timestamp.toEpochMilli()) : run);
        }
    }

    public String getInstanceId() {
        return instanceId;
    }

    public String getWorkflowNamespace() {
        return workflowNamespace;
    }

    public String getWorkflowName() {
        return workflowName;
    }

    public String getWorkflowVersion() {
        return workflowVersion;
    }

    public WorkflowDefinitionId getWorkflowId() {
        return new WorkflowDefinitionId(workflowNamespace, workflowName, workflowVersion);
    }

    public WorkflowStatus getStatus() {
        return status;
    }

    public Instant getStartTime() {
        return startTime;
    }

    public Instant getLastUpdateTime() {
        return lastUpdateTime;
    }

    public Instant getEndTime() {
        return endTime;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public JsonNode getInput() {
        return input;
    }

    public JsonNode getOutput() {
        return output;
    }

    public List<LifecycleEventSummary> getHistory() {
        return Collections.unmodifiableList(this.history);
    }

    static String truncate(String str) {
        if (str == null || str.length() <= 1024) {
            return str;
        }
        return str.substring(0, 1024) + "... (truncated)";
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this)
            return true;
        if (obj == null || obj.getClass() != this.getClass())
            return false;
        var that = (FlowInstance) obj;
        return Objects.equals(this.instanceId, that.instanceId) &&
                Objects.equals(this.workflowNamespace, that.workflowNamespace) &&
                Objects.equals(this.workflowName, that.workflowName) &&
                Objects.equals(this.workflowVersion, that.workflowVersion) &&
                Objects.equals(this.status, that.status) &&
                Objects.equals(this.startTime, that.startTime) &&
                Objects.equals(this.lastUpdateTime, that.lastUpdateTime) &&
                Objects.equals(this.endTime, that.endTime) &&
                Objects.equals(this.errorCode, that.errorCode) &&
                Objects.equals(this.errorMessage, that.errorMessage) &&
                Objects.equals(this.input, that.input) &&
                Objects.equals(this.output, that.output) &&
                Objects.equals(this.history, that.history);
    }

    @Override
    public int hashCode() {
        return Objects.hash(instanceId, workflowNamespace, workflowName, workflowVersion, status, startTime,
                lastUpdateTime, endTime, errorCode, errorMessage, input, output, history);
    }

    @Override
    public String toString() {
        return "FlowInstance[" +
                "instanceId=" + instanceId + ", " +
                "workflowNamespace=" + workflowNamespace + ", " +
                "workflowName=" + workflowName + ", " +
                "workflowVersion=" + workflowVersion + ", " +
                "status=" + status + ", " +
                "startTime=" + startTime + ", " +
                "lastUpdateTime=" + lastUpdateTime + ", " +
                "endTime=" + endTime + ", " +
                "errorCode=" + errorCode + ", " +
                "errorMessage=" + errorMessage + ", " +
                "input=" + input + ", " +
                "output=" + output + ", " +
                "history=" + history + ']';
    }

    public record LifecycleEventSummary(
            String type,
            String taskName,
            Instant timestamp,
            String details) {
    }
}

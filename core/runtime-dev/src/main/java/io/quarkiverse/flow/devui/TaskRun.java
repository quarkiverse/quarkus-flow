package io.quarkiverse.flow.devui;

import cloud.openworkflow.sdk.impl.WorkflowStatus;
import tools.jackson.databind.JsonNode;

/**
 * One execution of a task. Each loop iteration and each retry attempt is a separate run.
 *
 * @param id position and iteration, unique within the instance
 * @param parentId id of the run that contains this one, or {@code null} at the top level
 * @param startTime epoch milliseconds
 * @param endTime epoch milliseconds, or {@code null} while running
 */
public record TaskRun(
        String id,
        String parentId,
        int depth,
        String taskName,
        String position,
        int iteration,
        int retryAttempt,
        WorkflowStatus status,
        long startTime,
        Long endTime,
        JsonNode input,
        JsonNode output,
        String errorType,
        String errorMessage) {

    TaskRun completed(long endTime, JsonNode input, JsonNode output) {
        return ended(WorkflowStatus.COMPLETED, endTime, input, output, null, null);
    }

    TaskRun failed(long endTime, JsonNode input, String errorType, String errorMessage) {
        return ended(WorkflowStatus.FAULTED, endTime, input, null, errorType, errorMessage);
    }

    TaskRun cancelled(long endTime, JsonNode input) {
        return ended(WorkflowStatus.CANCELLED, endTime, input, null, null, null);
    }

    TaskRun closed(WorkflowStatus status, long endTime) {
        return ended(status, endTime, input, null, null, "The task did not report an end");
    }

    private TaskRun ended(WorkflowStatus status, long endTime, JsonNode input, JsonNode output, String errorType,
            String errorMessage) {
        return new TaskRun(id, parentId, depth, taskName, position, iteration, retryAttempt, status, startTime, endTime,
                input, output, errorType, errorMessage);
    }
}

package io.quarkiverse.flow.devui;

import java.util.List;

import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import io.smallrye.mutiny.Multi;

/**
 * Store abstraction for workflow instances in dev mode.
 */
public interface WorkflowInstanceStore {

    /**
     * Save or update a workflow instance record.
     * Uses instanceId as the primary key.
     */
    void saveOrUpdate(FlowInstance record);

    /**
     * Find a workflow instance by its instance ID.
     */
    FlowInstance findByInstanceId(String instanceId);

    /**
     * Find workflow instances by status with pagination.
     */
    List<FlowInstance> findByStatus(WorkflowStatus status, int page, int size);

    /**
     * List all workflow instances with pagination and sorting.
     */
    List<FlowInstance> listAll(int page, int size, Sort sort);

    /**
     * Find the instances of one workflow, the most recently started first.
     */
    List<FlowInstance> findByWorkflow(WorkflowDefinitionId workflowId);

    /**
     * Emits the instance ID of each record saved after the subscription.
     */
    Multi<String> changes();

    /**
     * Sorting options for listing workflow instances.
     */
    enum Sort {
        START_TIME_ASC,
        START_TIME_DESC,
        LAST_UPDATE_ASC,
        LAST_UPDATE_DESC,
        STATUS_ASC,
        STATUS_DESC
    }
}

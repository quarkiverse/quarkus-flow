package io.quarkiverse.flow.providers;

import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;

public record WorkflowTaskContext(WorkflowDefinitionId workflowId, String taskName) {

    public String workflowName() {
        return workflowId.name();
    }
}

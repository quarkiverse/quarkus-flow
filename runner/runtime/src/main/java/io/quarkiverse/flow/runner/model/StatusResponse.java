package io.quarkiverse.flow.runner.model;

import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.WorkflowStatus;

public record StatusResponse(String instanceId, WorkflowStatus status) {

    public static StatusResponse from(WorkflowInstance instance) {
        return new StatusResponse(instance.id(), instance.status());
    }
}

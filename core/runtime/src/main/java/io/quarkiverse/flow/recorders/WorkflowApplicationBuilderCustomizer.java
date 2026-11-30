package io.quarkiverse.flow.recorders;

import cloud.openworkflow.sdk.common.ServicePriority;
import cloud.openworkflow.sdk.impl.WorkflowApplication;

public interface WorkflowApplicationBuilderCustomizer extends ServicePriority<WorkflowApplicationBuilderCustomizer> {
    void customize(WorkflowApplication.Builder builder);
}

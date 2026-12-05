package io.quarkiverse.flow.providers;

import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.client.Invocation.Builder;

import org.eclipse.microprofile.config.ConfigProvider;

import cloud.openworkflow.sdk.http.jakarta.JakartaHttpRequestDecorator;
import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowContextData;

public class MetadataPropagationRequestDecorator implements JakartaHttpRequestDecorator {

    public static final String X_FLOW_INSTANCE_ID = "X-Flow-Instance-Id";
    public static final String X_FLOW_TASK_ID = "X-Flow-Task-Id";
    private final boolean enableMetadataPropagation;
    private final WorkflowContextData workflowContext;
    private final TaskContextData taskContext;

    public MetadataPropagationRequestDecorator(WorkflowContextData workflowContextData, TaskContextData taskContextData) {
        this.enableMetadataPropagation = ConfigProvider.getConfig()
                .getOptionalValue("quarkus.flow.http.client.enable-metadata-propagation", Boolean.class)
                .orElse(Boolean.TRUE);
        this.workflowContext = workflowContextData;
        this.taskContext = taskContextData;
    }

    @Override
    public void accept(Invocation.Builder requestBuilder) {
        if (enableMetadataPropagation) {
            requestBuilder.header(X_FLOW_INSTANCE_ID, workflowContext.instanceData().id())
                    .header(X_FLOW_TASK_ID, taskContext.position().jsonPointer());
        }

    }
}

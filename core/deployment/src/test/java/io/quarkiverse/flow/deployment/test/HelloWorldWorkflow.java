package io.quarkiverse.flow.deployment.test;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class HelloWorldWorkflow extends Flow {
    public Workflow descriptor() {
        return WorkflowBuilder
                .workflow("hello-world", "devui", "v1")
                .tasks(t -> t.set("setMessage", "${ .message }"))
                .build();
    }
}

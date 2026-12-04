package io.quarkiverse.flow.deployment.test.devui;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class EchoNameWorkflow extends Flow {
    public Workflow descriptor() {
        return WorkflowBuilder
                .workflow("echo-name", "flow", "0.1.0")
                .tasks(t -> t.set("setEcho", "${ \"Echo from test: \" + .name }"))
                .build();
    }
}

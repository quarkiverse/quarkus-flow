package io.quarkiverse.flow.deployment.test.metrics;

import static io.quarkiverse.flow.dsl.FlowDSL.set;
import static io.quarkiverse.flow.dsl.FlowWorkflowBuilder.workflow;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class SimpleFlow extends Flow {

    @Override
    public Workflow descriptor() {
        return workflow("named")
                .tasks(
                        set("{ \"message\": .message }"))
                .build();
    }
}

package io.quarkiverse.flow.runner.it;

import static io.quarkiverse.flow.dsl.FlowDSL.set;
import static io.quarkiverse.flow.dsl.FlowWorkflowBuilder.workflow;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class SimpleGreetingFlowV1_5 extends Flow {

    @Override
    public Workflow descriptor() {
        return workflow("simple-greeting", "test-namespace", "1.5.0")
                .tasks(
                        set(Map.of("greeting", "${.name + \" says hello from version v1.5.0!\"}")))
                .build();
    }
}

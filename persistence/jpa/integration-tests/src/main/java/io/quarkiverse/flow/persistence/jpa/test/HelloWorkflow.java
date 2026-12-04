package io.quarkiverse.flow.persistence.jpa.test;

import static io.quarkiverse.flow.dsl.FlowDSL.set;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;

@ApplicationScoped
public class HelloWorkflow extends Flow {

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder.workflow("hello")
                .tasks(set("{ message: \"hello world!\" }"))
                .build();

    }

}

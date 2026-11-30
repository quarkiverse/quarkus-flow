package io.quarkiverse.flow.it;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class HelloWorkflow extends Flow {

    public Workflow descriptor() {
        return WorkflowBuilder.workflow("hello")
                .tasks(t -> t.set("sayHelloWorld", "{ message: \"hello world!\" }"))
                .build();
    }

}

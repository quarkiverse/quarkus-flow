package io.quarkiverse.flow.deployment.test;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import io.quarkiverse.flow.Flow;
import io.smallrye.common.annotation.Identifier;

@ApplicationScoped
@Identifier("greetings")
public class GreetingsWorkflow extends Flow {

    @Override
    public Workflow descriptor() {
        return WorkflowBuilder.workflow()
                .tasks(t -> t.set(s -> s.expr("{ message: \"Saludos \" + .name }").when(".language == \"spanish\""))
                        .set(s -> s.expr("{ message: \"Salve \" + .name }").when(".language == \"portuguese\""))
                        .set(s -> s.expr("{ message: \"Howdy \" + .name }").when(".language == \"english\"")))
                .build();
    }

}

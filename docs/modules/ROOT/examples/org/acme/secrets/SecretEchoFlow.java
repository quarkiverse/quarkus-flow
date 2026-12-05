package org.acme.secrets;

import static io.quarkiverse.flow.dsl.FlowWorkflowBuilder.workflow;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class SecretEchoFlow extends Flow {
    @Override
    public Workflow descriptor() {
        return workflow()
                .use(u -> u.secrets("mySecret")) // declare the handle
                .tasks(t -> t.set("${ $secret.mySecret.password }")) // -> "s3cr3t!"
                .build();
    }
}

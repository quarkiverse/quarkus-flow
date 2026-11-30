package io.quarkiverse.flow.deployment.test.secrets;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class SecretEchoWorkflow extends Flow {

    @Override
    public Workflow descriptor() {
        return WorkflowBuilder
                .workflow()
                .use(u -> u.secrets("mySecret")) // refer to the credentials provider via secret name
                .tasks(t -> t.set("${ $secret.mySecret.password }")) // will resolve to "s3cr3t!"
                .build();
    }
}

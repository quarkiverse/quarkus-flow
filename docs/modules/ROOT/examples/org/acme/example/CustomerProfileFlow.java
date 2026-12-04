package org.acme.example;

import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.basic;
import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.secret;
import static io.quarkiverse.flow.dsl.FlowDSL.get;
import static io.quarkiverse.flow.dsl.FlowWorkflowBuilder.workflow;

import java.net.URI;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class CustomerProfileFlow extends Flow {

    @ConfigProperty(name = "demo.server", defaultValue = "http://localhost:8080")
    String securedServer;

    @Override
    public Workflow descriptor() {
        URI endpoint = URI.create(securedServer + "/secure/profile");

        return workflow("secure-customer-profile")
                // Load secrets into workflow data (see secrets documentation)
                .use(secret("demo"))
                .tasks(
                        // GET with HTTP Basic credentials taken from the secret
                        get(endpoint, basic("${ $secret.demo.username }", "${ $secret.demo.password }")))
                .build();
    }
}

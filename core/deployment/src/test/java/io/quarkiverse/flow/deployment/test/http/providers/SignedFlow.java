package io.quarkiverse.flow.deployment.test.http.providers;

import static io.quarkiverse.flow.dsl.FlowDSL.post;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;

@ApplicationScoped
public class SignedFlow extends Flow {

    @ConfigProperty(name = "org.acme.base")
    String base;

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder
                .workflow("signed")
                .tasks(post(Map.of("hello", "world"), base + "/signed"))
                .build();
    }
}

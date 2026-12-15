package io.quarkiverse.flow.it;

import static io.quarkiverse.flow.dsl.FlowDSL.post;
import static io.quarkiverse.flow.dsl.FlowWorkflowBuilder.workflow;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class StampedHttpWorkflow extends Flow {

    // Only set by StampedHttpResourceTest's test resource; the default keeps other tests booting.
    @ConfigProperty(name = "org.acme.stamped.endpoint", defaultValue = "http://localhost:0/stamped")
    String endpoint;

    @Override
    public Workflow descriptor() {
        return workflow("stamped-http")
                .tasks(post(Map.of("hello", "world"), endpoint))
                .build();
    }
}

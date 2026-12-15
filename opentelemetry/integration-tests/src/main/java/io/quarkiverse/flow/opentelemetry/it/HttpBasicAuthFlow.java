package io.quarkiverse.flow.opentelemetry.it;

import static io.quarkiverse.flow.dsl.FlowDSL.basic;
import static io.quarkiverse.flow.dsl.FlowDSL.function;
import static io.quarkiverse.flow.dsl.FlowDSL.post;
import static io.quarkiverse.flow.dsl.FlowWorkflowBuilder.workflow;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;

/**
 * HTTP call tasks with basic authentication: the request is sent once the auth provider's future completes.
 */
@ApplicationScoped
public class HttpBasicAuthFlow extends Flow {

    public static final String NAME = "http-basic-auth";

    @Override
    public Workflow descriptor() {
        return workflow(NAME)
                .tasks(post("auth1", Map.of("message", "one"), "${ $workflow.input.baseUrl + \"/http-echo/one\" }",
                        basic("flow", "secret")),
                        function("java2", (Map<String, Object> input) -> input),
                        post("auth3", Map.of("message", "three"), "${ $workflow.input.baseUrl + \"/http-echo/three\" }",
                                basic("flow", "secret")))
                .build();
    }
}

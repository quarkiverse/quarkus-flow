package io.quarkiverse.flow.opentelemetry.it;

import static io.quarkiverse.flow.dsl.FlowDSL.function;
import static io.quarkiverse.flow.dsl.FlowDSL.post;
import static io.quarkiverse.flow.dsl.FlowWorkflowBuilder.workflow;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;

/**
 * Java function tasks with inferred types, whose body runs on the workflow's managed executor, followed by HTTP call
 * tasks. Used to check that the Java task span does not leak into the following tasks.
 */
@ApplicationScoped
public class HttpAfterJavaFlow extends Flow {

    public static final String NAME = "http-after-java";

    @Override
    public Workflow descriptor() {
        return workflow(NAME)
                .tasks(function("java1", (Map<String, Object> input) -> input),
                        post("http2", Map.of("message", "two"), "${ $workflow.input.baseUrl + \"/http-echo/two\" }"),
                        function("java3", (Map<String, Object> input) -> input),
                        post("http4", Map.of("message", "four"), "${ $workflow.input.baseUrl + \"/http-echo/four\" }"))
                .build();
    }
}

package io.quarkiverse.flow.deployment.test.http.spi;

import static io.quarkiverse.flow.dsl.FlowDSL.post;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;

public class FilteredHttpFlows {

    static final String ENDPOINT = "${ .baseUrl + \"/filter-echo\" }";

    @ApplicationScoped
    public static class DefaultClientFlow extends Flow {
        @Override
        public Workflow descriptor() {
            return FlowWorkflowBuilder.workflow("spiDefault")
                    .tasks(post("callEcho", Map.of("hello", "world"), ENDPOINT))
                    .build();
        }
    }

    @ApplicationScoped
    public static class NamedClientFlow extends Flow {
        @Override
        public Workflow descriptor() {
            return FlowWorkflowBuilder.workflow("spiNamed")
                    .tasks(post("callEcho", Map.of("hello", "world"), ENDPOINT))
                    .build();
        }
    }
}

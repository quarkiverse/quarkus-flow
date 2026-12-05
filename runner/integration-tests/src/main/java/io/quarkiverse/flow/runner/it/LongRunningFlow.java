package io.quarkiverse.flow.runner.it;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import cloud.openworkflow.sdk.fluent.spec.dsl.DSL;
import io.quarkiverse.flow.Flow;

/**
 * Long-running workflow that sleeps for 5 seconds.
 * Used to test async execution where wait=false should return RUNNING status immediately.
 */
@ApplicationScoped
public class LongRunningFlow extends Flow {

    @Override
    public Workflow descriptor() {
        return WorkflowBuilder.workflow("long-running", "test-namespace", "1.0.0")
                .tasks(
                        DSL.set("${ { \"start\": now } }"),
                        DSL.wait("waitTask", t -> t.duration(d -> d.seconds(5))),
                        DSL.set("${ . + { \"end\": now } }"))
                .build();
    }
}

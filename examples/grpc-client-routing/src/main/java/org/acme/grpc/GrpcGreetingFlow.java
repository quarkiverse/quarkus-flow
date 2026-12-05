package org.acme.grpc;

import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.grpc;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkiverse.flow.Flow;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;

@ApplicationScoped
public class GrpcGreetingFlow extends Flow {

    @Override
    public Workflow descriptor() {
        return WorkflowBuilder.workflow("grpcGreeting")
                .tasks(tasks -> tasks.grpc("greet",
                        grpc()
                                .proto("proto/greeter.proto")
                                .service("Greeter", "localhost")
                                .method("SayHello")
                                .argument("name", "${ .name }")))
                .build();
    }
}

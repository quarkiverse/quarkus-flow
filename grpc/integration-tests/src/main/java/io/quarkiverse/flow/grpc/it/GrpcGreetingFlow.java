package io.quarkiverse.flow.grpc.it;

import static cloud.openworkflow.sdk.fluent.spec.dsl.DSL.grpc;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.fluent.spec.WorkflowBuilder;
import io.quarkiverse.flow.Flow;

@ApplicationScoped
public class GrpcGreetingFlow extends Flow {

    @ConfigProperty(name = "quarkus.http.port")
    int grpcPort;

    @Override
    public Workflow descriptor() {
        return WorkflowBuilder.workflow("grpcGreeting")
                .tasks(tasks -> tasks.grpc("greet",
                        grpc()
                                .proto("proto/greeter.proto")
                                .service("Greeter", "localhost", grpcPort)
                                .method("SayHello")
                                .argument("name", "${ .name }")))
                .build();
    }
}

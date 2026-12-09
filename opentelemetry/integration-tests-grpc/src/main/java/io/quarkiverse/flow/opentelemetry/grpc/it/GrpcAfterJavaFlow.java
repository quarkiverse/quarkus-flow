package io.quarkiverse.flow.opentelemetry.grpc.it;

import static io.quarkiverse.flow.dsl.FlowDSL.call;
import static io.quarkiverse.flow.dsl.FlowDSL.function;
import static io.quarkiverse.flow.dsl.FlowDSL.grpc;
import static io.quarkiverse.flow.dsl.FlowWorkflowBuilder.workflow;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;

import cloud.openworkflow.sdk.api.types.Workflow;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.dsl.FuncCallGrpcStep;

/**
 * Java function tasks, whose body runs on the workflow's managed executor, followed by gRPC call tasks. The calls go
 * through the Quarkus {@code flowGrpc} client, whose port is the test gRPC server's; the port below is not used.
 */
@ApplicationScoped
public class GrpcAfterJavaFlow extends Flow {

    public static final String NAME = "grpc-after-java";

    @Override
    public Workflow descriptor() {
        return workflow(NAME)
                .tasks(function("java1", (Map<String, Object> input) -> input),
                        call("grpc2", sayHello()),
                        function("java3", (Map<String, Object> input) -> Map.of("name", "again")),
                        call("grpc4", sayHello()))
                .build();
    }

    private static FuncCallGrpcStep sayHello() {
        return grpc()
                .proto("proto/greeter.proto")
                .service("Greeter", "localhost", 9000)
                .method("SayHello")
                .argument("name", "${ .name }");
    }
}

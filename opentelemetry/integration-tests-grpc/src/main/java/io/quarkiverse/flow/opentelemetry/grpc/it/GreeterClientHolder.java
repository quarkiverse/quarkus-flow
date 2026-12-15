package io.quarkiverse.flow.opentelemetry.grpc.it;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.arc.Unremovable;
import io.quarkus.grpc.GrpcClient;

/**
 * Makes Quarkus create the {@code flowGrpc} channel. Without an injection point Quarkus doesn't create it, and the gRPC
 * call tasks fall back to the SDK's default channel, which has no client span.
 */
@ApplicationScoped
@Unremovable
public class GreeterClientHolder {

    @GrpcClient("flowGrpc")
    MutinyGreeterGrpc.MutinyGreeterStub stub;
}

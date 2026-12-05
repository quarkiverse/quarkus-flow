package io.quarkiverse.flow.opentelemetry.grpc.it;

import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

import io.smallrye.mutiny.Uni;

@Path("grpc-workflows")
public class GrpcWorkflowResource {

    @Inject
    GrpcAfterJavaFlow flow;

    @POST
    @Path(GrpcAfterJavaFlow.NAME)
    public Uni<Map<String, Object>> start(Map<String, Object> input) {
        return flow.startInstance(input).map(output -> output.asMap().orElseThrow());
    }
}

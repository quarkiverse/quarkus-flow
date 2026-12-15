package io.quarkiverse.flow.it;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import jakarta.inject.Inject;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

@Path("/stamped")
public class StampedHttpResource {

    @Inject
    StampedHttpWorkflow workflow;

    @POST
    public CompletableFuture<String> run() {
        return workflow.instance(Map.of())
                .start()
                .thenApply(model -> model.asText().orElseThrow());
    }
}

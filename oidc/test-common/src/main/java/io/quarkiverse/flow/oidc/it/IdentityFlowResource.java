package io.quarkiverse.flow.oidc.it;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import cloud.openworkflow.sdk.impl.WorkflowError;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import io.smallrye.mutiny.Uni;

/**
 * Starts the workflow from different kinds of caller. No endpoint requires authentication, so anonymous requests
 * reach the workflow too. A failed workflow answers 502 with the workflow error's {@code status}, {@code title} and
 * {@code details}.
 */
@Path("/identity")
@Produces(MediaType.APPLICATION_JSON)
public class IdentityFlowResource {

    @Inject
    IdentityExchangeFlow exchange;

    /** Worker thread (non-reactive return type). */
    @GET
    @Path("/exchange/blocking")
    public Response exchangeBlocking() {
        return run(() -> exchange.instance(Map.of()).start());
    }

    /** Event loop (reactive return type). */
    @GET
    @Path("/exchange/reactive")
    public Uni<Response> exchangeReactive() {
        return Uni.createFrom().completionStage(exchange.instance(Map.of()).start())
                .map(output -> Response.ok(output.asJavaObject()).build())
                .onFailure().recoverWithItem(IdentityFlowResource::failure);
    }

    /** Started from another thread, as user code that offloads the start would do. */
    @GET
    @Path("/exchange/offloaded")
    public Response exchangeOffloaded() {
        return run(() -> CompletableFuture.supplyAsync(() -> exchange.instance(Map.of()).start())
                .thenCompose(started -> started));
    }

    private static Response run(Supplier<CompletableFuture<WorkflowModel>> start) {
        try {
            return Response.ok(start.get().join().asJavaObject()).build();
        } catch (CompletionException e) {
            return failure(e);
        }
    }

    private static Response failure(Throwable error) {
        Throwable cause = error;
        while (cause != null && !(cause instanceof WorkflowException)) {
            cause = cause.getCause();
        }
        Map<String, Object> body = new HashMap<>();
        if (cause instanceof WorkflowException workflowException) {
            WorkflowError workflowError = workflowException.getWorkflowError();
            body.put("status", workflowError.status());
            body.put("title", String.valueOf(workflowError.title()));
            body.put("details", String.valueOf(workflowError.details()));
        } else {
            body.put("status", -1);
        }
        return Response.status(Response.Status.BAD_GATEWAY).entity(body).build();
    }
}

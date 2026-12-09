package io.quarkiverse.flow.oidc.it;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import cloud.openworkflow.sdk.impl.WorkflowError;
import cloud.openworkflow.sdk.impl.WorkflowException;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import io.quarkiverse.flow.Flow;
import io.quarkiverse.flow.oidc.cache.TokenCacheRepository;

/**
 * Starts the token propagation/exchange workflows. The {@code subject} query parameter becomes the {@code subjectToken}
 * workflow input. A failed workflow answers 502 with the workflow error's {@code status}, {@code title} and
 * {@code details}.
 */
@Path("/tokens")
@Produces(MediaType.APPLICATION_JSON)
public class TokenFlowResource {

    @Inject
    TokenExchangeFlow exchange;

    @Inject
    ShortLivedTokenFlow shortLived;

    @Inject
    RenewableExchangeFlow renewable;

    @Inject
    TokenPropagationFlow propagation;

    @Inject
    OpenApiTokenPropagationFlow openApiPropagation;

    @Inject
    CachedClientCredentialsFlow clientCredentials;

    @Inject
    TokenCacheRepository tokenCache;

    @GET
    @Path("/exchange")
    public Response exchange(@QueryParam("subject") String subject) {
        return run(exchange, subject);
    }

    /** Starts one instance per {@code subject} at the same time and waits for all of them. */
    @GET
    @Path("/exchange/concurrent")
    public Response exchangeConcurrently(@QueryParam("subject") List<String> subjects) {
        List<CompletableFuture<WorkflowModel>> runs = subjects.stream()
                .map(subject -> exchange.instance(input(subject)).start())
                .toList();
        try {
            CompletableFuture.allOf(runs.toArray(CompletableFuture[]::new)).join();
            return Response.ok(Map.of("instances", runs.size())).build();
        } catch (CompletionException e) {
            return failure(e);
        }
    }

    @GET
    @Path("/renewable")
    public Response renewable(@QueryParam("subject") String subject) {
        return run(renewable, subject);
    }

    @GET
    @Path("/short-lived")
    public Response shortLived(@QueryParam("subject") String subject) {
        return run(shortLived, subject);
    }

    @GET
    @Path("/propagation")
    public Response propagation(@QueryParam("subject") String subject) {
        return run(propagation, subject);
    }

    @GET
    @Path("/propagation/openapi")
    public Response openApiPropagation(@QueryParam("subject") String subject) {
        return run(openApiPropagation, subject);
    }

    @GET
    @Path("/client-credentials")
    public Response clientCredentials() {
        return run(clientCredentials, null);
    }

    @GET
    @Path("/cache/size")
    public Map<String, Integer> cacheSize() {
        return Map.of("size", tokenCache.size());
    }

    private static Response run(Flow flow, String subject) {
        try {
            WorkflowModel output = flow.instance(input(subject)).start().join();
            return Response.ok(output.asJavaObject()).build();
        } catch (CompletionException e) {
            return failure(e);
        }
    }

    private static Map<String, Object> input(String subject) {
        Map<String, Object> input = new HashMap<>();
        if (subject != null) {
            input.put("subjectToken", subject);
        }
        return input;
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
            body.put("title", String.valueOf(error.getCause()));
        }
        return Response.status(Response.Status.BAD_GATEWAY).entity(body).build();
    }
}

package io.quarkiverse.flow.oidc.it;

import java.util.HashMap;
import java.util.Map;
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

/**
 * Starts the token exchange workflow. The {@code subject} query parameter becomes the {@code subjectToken} workflow
 * input. A failed workflow answers 502 with the workflow error's {@code status}, {@code title} and {@code details}.
 */
@Path("/tokens")
@Produces(MediaType.APPLICATION_JSON)
public class TokenFlowResource {

    @Inject
    TokenExchangeFlow exchange;

    @GET
    @Path("/exchange")
    public Response exchange(@QueryParam("subject") String subject) {
        return run(exchange, subject);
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

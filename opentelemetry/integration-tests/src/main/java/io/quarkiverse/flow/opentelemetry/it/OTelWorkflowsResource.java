package io.quarkiverse.flow.opentelemetry.it;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;

<<<<<<< HEAD
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.opentelemetry.api.trace.Tracer;
=======
import cloud.openworkflow.sdk.impl.WorkflowInstance;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
>>>>>>> main
import io.quarkiverse.flow.Flow;
import io.smallrye.common.annotation.Identifier;
import io.smallrye.mutiny.Uni;
import tools.jackson.databind.node.ObjectNode;

@Path("otel-workflows")
public class OTelWorkflowsResource {

    public static final String AFTER_WORKFLOW_SPAN = "after-workflow";

    @Inject
    @Identifier("otel:otel-set-task:1.0.0")
    Flow setTaskFlow;

    @Inject
    @Identifier("otel:otel-do-task:1.0.0")
    Flow doTaskFlow;

    @Inject
    @Identifier("otel:otel-fork-task:1.0.0")
    Flow forkTaskFlow;

    @Inject
    @Identifier("otel:otel-switch-task:1.0.0")
    Flow switchTaskFlow;

    @Inject
    @Identifier("otel:otel-for-task:1.0.0")
    Flow forTaskFlow;

    @Inject
    @Identifier("otel:otel-raise-task:1.0.0")
    Flow raiseTaskFlow;

    @Inject
    @Identifier("otel:otel-try-task:1.0.0")
    Flow tryTaskFlow;

    @Inject
    @Identifier("otel:otel-emit-task:1.0.0")
    Flow emitTaskFlow;

    @Inject
    @Identifier("otel:otel-wait-task:1.0.0")
    Flow waitTaskFlow;

    @Inject
    @Identifier("otel:otel-run-task:1.0.0")
    Flow runTaskFlow;

    @Inject
    @Identifier("otel:otel-listen-task:1.0.0")
    Flow listenTaskFlow;

    @Path("otel-set-task")
    @POST
    public Uni<Map<String, Object>> postSetTaskFlow(ObjectNode input) {
        return doCall(setTaskFlow, input);
    }

    @Path("otel-do-task")
    @POST
    public Uni<Map<String, Object>> postDoTaskFlow(ObjectNode input) {
        return doCall(doTaskFlow, input);
    }

    @Path("otel-fork-task")
    @POST
    public Uni<Map<String, Object>> postForkTaskFlow(ObjectNode input) {
        return doCall(forkTaskFlow, input);
    }

    @Path("otel-switch-task")
    @POST
    public Uni<Map<String, Object>> postSwitchTaskFlow(ObjectNode input) {
        return doCall(switchTaskFlow, input);
    }

    @Path("otel-for-task")
    @POST
    public Uni<Map<String, Object>> postForTaskFlow(ObjectNode input) {
        return doCall(forTaskFlow, input);
    }

    @Path("otel-raise-task")
    @POST
    public Uni<Map<String, Object>> postRaiseTaskFlow(ObjectNode input) {
        return doCall(raiseTaskFlow, input);
    }

    @Path("otel-try-task")
    @POST
    public Uni<Map<String, Object>> postTryTaskFlow(ObjectNode input) {
        return doCall(tryTaskFlow, input);
    }

    @Path("otel-emit-task")
    @POST
    public Uni<Map<String, Object>> postEmitTaskFlow(ObjectNode input) {
        return doCall(emitTaskFlow, input);
    }

    @Path("otel-wait-task")
    @POST
    public Uni<Map<String, Object>> postWaitTaskFlow(ObjectNode input) {
        return doCall(waitTaskFlow, input);
    }

    @Path("otel-run-task")
    @POST
    public Uni<Map<String, Object>> postRunTaskFlow(ObjectNode input) {
        return doCall(runTaskFlow, input);
    }

    @Inject
    @Identifier("otel:otel-http-simple:1.0.0")
    Flow httpSimpleFlow;

    @Inject
    @Identifier("otel:otel-http-fork:1.0.0")
    Flow httpForkFlow;

    @Path("otel-http-simple")
    @POST
    public Uni<Map<String, Object>> postHttpSimpleFlow(ObjectNode input) {
        return doCall(httpSimpleFlow, input);
    }

    @Path("otel-http-fork")
    @POST
    public Uni<Map<String, Object>> postHttpForkFlow(ObjectNode input) {
        return doCall(httpForkFlow, input);
    }

    @Inject
    @Identifier("otel:otel-openapi:1.0.0")
    Flow openApiFlow;

    @Inject
    HttpAfterJavaFlow httpAfterJavaFlow;

    @Inject
    HttpBasicAuthFlow httpBasicAuthFlow;

    @Inject
    Tracer tracer;

    @Path("otel-openapi")
    @POST
    public Uni<Map<String, Object>> postOpenApiFlow(ObjectNode input) {
        return doCall(openApiFlow, input);
    }

    /**
     * Also records an {@value #AFTER_WORKFLOW_SPAN} span once the workflow has completed, which must be a child of
     * the request's server span rather than of one of the workflow's tasks.
     */
    @Path(HttpAfterJavaFlow.NAME)
    @POST
    public Uni<Map<String, Object>> postHttpAfterJavaFlow(ObjectNode input) {
        return doCall(httpAfterJavaFlow, input)
                .onItem().invoke(() -> tracer.spanBuilder(AFTER_WORKFLOW_SPAN).startSpan().end());
    }

    @Path(HttpBasicAuthFlow.NAME)
    @POST
    public Uni<Map<String, Object>> postHttpBasicAuthFlow(ObjectNode input) {
        return doCall(httpBasicAuthFlow, input);
    }

    /**
     * Starts an instance that waits for an event that is never sent, cancels it once it is WAITING and returns its id.
     */
    @Path("otel-listen-task/cancel")
    @POST
    public Map<String, Object> startAndCancelListenTaskFlow() throws InterruptedException {
        return startAndCancel(listenTaskFlow);
    }

    /**
     * Starts an instance, cancels it once it is WAITING in its first wait task and returns its id.
     */
    @Path("otel-wait-task/cancel")
    @POST
    public Map<String, Object> startAndCancelWaitTaskFlow() throws InterruptedException {
        return startAndCancel(waitTaskFlow);
    }

    private static Map<String, Object> startAndCancel(Flow flow) throws InterruptedException {
        var instance = flow.instance();
        instance.start();
        var deadline = Instant.now().plus(Duration.ofSeconds(10));
        while (instance.status() != WorkflowStatus.WAITING) {
            if (Instant.now().isAfter(deadline)) {
                throw new InstanceNotWaitingException(instance);
            }
            Thread.sleep(10);
        }
        return Map.of("id", instance.id(), "cancelled", instance.cancel());
    }

    static class InstanceNotWaitingException extends RuntimeException {
        InstanceNotWaitingException(WorkflowInstance instance) {
            super("Instance %s never reached WAITING, status: %s".formatted(instance.id(), instance.status()));
        }
    }

    Uni<Map<String, Object>> doCall(Flow flow, ObjectNode input) {
        return flow.startInstance(input)
                .onItem()
                .transform(result -> result.asMap().orElse(new HashMap<>()));
    }
}

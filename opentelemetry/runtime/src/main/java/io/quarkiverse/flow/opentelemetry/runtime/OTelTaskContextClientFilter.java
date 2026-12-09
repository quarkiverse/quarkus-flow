package io.quarkiverse.flow.opentelemetry.runtime;

import static io.quarkiverse.flow.opentelemetry.runtime.OTelTaskContextRequestDecorator.TASK_CONTEXT_PROPERTY;

import jakarta.ws.rs.client.ClientRequestContext;

import io.opentelemetry.context.Context;
import io.quarkiverse.flow.internal.FlowHttpClientRequestFilter;
import io.quarkus.opentelemetry.runtime.QuarkusContextStorage;
import io.smallrye.common.vertx.ContextLocals;
import io.smallrye.common.vertx.VertxContext;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpClientRequest;

/**
 * Makes the task context stored by {@link OTelTaskContextRequestDecorator} the parent of the HTTP client span.
 * <p>
 * Flow's HTTP client spans are created by the Quarkus Vert.x HTTP client tracer, which takes the parent from the OTel
 * context stored in the Vert.x context that sends the request: the REST client's per-request duplicated context. This
 * filter attaches the task context to that context and to the current duplicated context, if any, and keeps it in a
 * local of the per-request context.
 * <p>
 * Before sending, the REST client switches to the per-request context and restores there the OTel context of the thread
 * that ran the filters, which replaces the task context when that thread is not a Vert.x thread (a workflow started
 * outside a request). {@link #customizeRequest(HttpClientRequest)} runs after that, just before the request headers are
 * written, and attaches the kept task context again.
 * <p>
 * The attach is never closed: both contexts are duplicated contexts private to this request. Nothing is attached to a
 * root (shared) Vert.x context, or when there is no current Vert.x context.
 */
public class OTelTaskContextClientFilter implements FlowHttpClientRequestFilter {

    /**
     * Run before any other filter, so filters that create spans already see the task context.
     */
    static final int PRIORITY = 1;

    /**
     * Property under which the Quarkus REST client stores the request's Vert.x context.
     */
    static final String REQUEST_VERTX_CONTEXT_PROPERTY = "__context";

    @Override
    public int priority() {
        return PRIORITY;
    }

    @Override
    public void filter(ClientRequestContext request) {
        if (!(request.getProperty(TASK_CONTEXT_PROPERTY) instanceof Context taskContext)) {
            return;
        }
        if (request.getProperty(REQUEST_VERTX_CONTEXT_PROPERTY) instanceof io.vertx.core.Context requestContext
                && VertxContext.isDuplicatedContext(requestContext)) {
            ContextLocals.put(requestContext, TASK_CONTEXT_PROPERTY, taskContext);
            attachIfDuplicated(requestContext, taskContext);
        }
        attachIfDuplicated(Vertx.currentContext(), taskContext);
    }

    /**
     * Attaches the task context again just before the request is sent: between this filter and the send, the REST
     * client switches to its per-request context and restores the caller thread's OTel context there, which can replace
     * the task context attached by {@link #filter(ClientRequestContext)}.
     */
    @Override
    public void customizeRequest(HttpClientRequest request) {
        io.vertx.core.Context current = Vertx.currentContext();
        if (current != null && VertxContext.isDuplicatedContext(current)) {
            ContextLocals.<Context> get(current, TASK_CONTEXT_PROPERTY)
                    .ifPresent(taskContext -> attachIfDuplicated(current, taskContext));
        }
    }

    @SuppressWarnings("resource")
    private static void attachIfDuplicated(io.vertx.core.Context vertxContext, Context taskContext) {
        if (vertxContext != null && VertxContext.isDuplicatedContext(vertxContext)) {
            QuarkusContextStorage.INSTANCE.attach(vertxContext, taskContext);
        }
    }
}

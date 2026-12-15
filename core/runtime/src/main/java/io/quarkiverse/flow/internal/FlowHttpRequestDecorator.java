package io.quarkiverse.flow.internal;

import java.util.List;
import java.util.ServiceLoader;

import jakarta.ws.rs.client.Invocation;

import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowContextData;

/**
 * Decorates the request that an HTTP or OpenAPI call task sends, with access to the running workflow and task.
 * <p>
 * The SDK takes a single list of request decorators, which Quarkus Flow supplies, so integrations such as
 * {@code quarkus-flow-opentelemetry} contribute decorators through this SPI instead. Implementations are discovered
 * with {@link ServiceLoader} and registered in {@code META-INF/services}; they are loaded once per
 * {@code WorkflowApplication}.
 * <p>
 * Decorators are called on the thread that builds the request, before it is sent. They are shared by every task, so
 * implementations must be stateless and thread-safe.
 */
public interface FlowHttpRequestDecorator {

    /**
     * @param request the request about to be sent
     * @param workflowContext the workflow instance running the task
     * @param taskContext the task sending the request
     */
    void decorate(Invocation.Builder request, WorkflowContextData workflowContext, TaskContextData taskContext);

    /**
     * Discovers the registered decorators with the thread context class loader, or this interface's class loader when
     * there is none. In Quarkus dev and test modes, the context class loader also sees the application's own services.
     *
     * @return every registered decorator, or an empty list when none is registered
     */
    static List<FlowHttpRequestDecorator> all() {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = FlowHttpRequestDecorator.class.getClassLoader();
        }
        return ServiceLoader.load(FlowHttpRequestDecorator.class, classLoader)
                .stream()
                .map(ServiceLoader.Provider::get)
                .toList();
    }
}

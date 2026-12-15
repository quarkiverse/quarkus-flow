package io.quarkiverse.flow.internal;

import java.util.List;
import java.util.ServiceLoader;

import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.client.ClientRequestFilter;

import io.vertx.core.http.HttpClientRequest;

/**
 * A {@link ClientRequestFilter} that Quarkus Flow registers on every JAX-RS client it builds for HTTP and OpenAPI call
 * tasks (see {@code HttpClientProvider}).
 * <p>
 * Global {@code @Provider} client filters are not applied to these clients, so integrations such as
 * {@code quarkus-flow-opentelemetry} contribute filters through this SPI instead. Implementations are discovered with
 * {@link ServiceLoader} and registered in {@code META-INF/services}; they are loaded once per {@code HttpClientProvider}.
 * <p>
 * Clients are built once per configuration and shared by every task using it, so implementations must be stateless
 * and thread-safe.
 */
public interface FlowHttpClientRequestFilter extends ClientRequestFilter {

    /**
     * @return the JAX-RS priority the filter is registered with; lower values run first
     */
    default int priority() {
        return Priorities.USER;
    }

    /**
     * Called with the Vert.x request once it has been created, on the Vert.x context that sends it, and before its headers
     * are written. Only called when the client is built by the Quarkus REST client.
     *
     * @param request the Vert.x request about to be sent
     */
    default void customizeRequest(HttpClientRequest request) {
    }

    /**
     * Discovers the registered filters with the thread context class loader, or this interface's class loader when
     * there is none. In Quarkus dev and test modes, the context class loader also sees the application's own services.
     *
     * @return every registered filter, or an empty list when none is registered
     */
    static List<FlowHttpClientRequestFilter> all() {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = FlowHttpClientRequestFilter.class.getClassLoader();
        }
        return ServiceLoader.load(FlowHttpClientRequestFilter.class, classLoader)
                .stream()
                .map(ServiceLoader.Provider::get)
                .toList();
    }
}

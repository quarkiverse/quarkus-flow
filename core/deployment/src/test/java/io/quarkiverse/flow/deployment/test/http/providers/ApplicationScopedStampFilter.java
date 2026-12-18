package io.quarkiverse.flow.deployment.test.http.providers;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;

/**
 * Normal-scoped filter: the container hands out a client proxy, which must still be registered as a filter.
 */
@ApplicationScoped
public class ApplicationScopedStampFilter implements ClientRequestFilter {

    public static final String HEADER = "X-Scoped";

    @Override
    public void filter(ClientRequestContext requestContext) {
        requestContext.getHeaders().putSingle(HEADER, "proxy");
    }
}

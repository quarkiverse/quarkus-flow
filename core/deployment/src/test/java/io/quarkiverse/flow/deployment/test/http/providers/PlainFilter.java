package io.quarkiverse.flow.deployment.test.http.providers;

import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;

/**
 * Request filter without a bean-defining annotation: not a CDI bean, so it cannot be used as a Flow HTTP provider.
 */
public class PlainFilter implements ClientRequestFilter {

    @Override
    public void filter(ClientRequestContext requestContext) {
        requestContext.getHeaders().putSingle("X-Plain", "never");
    }
}

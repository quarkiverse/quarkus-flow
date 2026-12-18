package io.quarkiverse.flow.deployment.test.http.providers;

import jakarta.inject.Singleton;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;

/**
 * Filter bean that is neither injected nor listed in any Flow HTTP client {@code providers}: ArC must remove it.
 */
@Singleton
public class UnrelatedFilter implements ClientRequestFilter {

    @Override
    public void filter(ClientRequestContext requestContext) {
        requestContext.getHeaders().putSingle("X-Unrelated", "never");
    }
}

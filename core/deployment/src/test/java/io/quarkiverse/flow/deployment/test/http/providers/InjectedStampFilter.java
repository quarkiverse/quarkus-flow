package io.quarkiverse.flow.deployment.test.http.providers;

import jakarta.inject.Singleton;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;

import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * CDI request filter that nothing injects: it is only referenced from configuration.
 */
@Singleton
public class InjectedStampFilter implements ClientRequestFilter {

    public static final String HEADER = "X-Injected";

    @ConfigProperty(name = "test.stamp")
    String stamp;

    @Override
    public void filter(ClientRequestContext requestContext) {
        requestContext.getHeaders().putSingle(HEADER, String.valueOf(stamp));
    }
}

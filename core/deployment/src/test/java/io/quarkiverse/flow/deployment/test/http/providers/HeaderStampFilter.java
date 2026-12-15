package io.quarkiverse.flow.deployment.test.http.providers;

import jakarta.inject.Singleton;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;

/**
 * Request filter that stamps every request it sees.
 */
@Singleton
public class HeaderStampFilter implements ClientRequestFilter {

    public static final String HEADER = "X-Stamp";

    @Override
    public void filter(ClientRequestContext requestContext) {
        requestContext.getHeaders().putSingle(HEADER, "plain");
    }
}

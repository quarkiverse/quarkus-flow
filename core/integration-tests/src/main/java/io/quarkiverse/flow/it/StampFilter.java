package io.quarkiverse.flow.it;

import jakarta.inject.Singleton;
import jakarta.ws.rs.client.ClientRequestContext;
import jakarta.ws.rs.client.ClientRequestFilter;

/**
 * Request filter bean registered on the "stamped" Flow HTTP client via
 * {@code quarkus.flow.http.client.named.stamped.providers}.
 */
@Singleton
public class StampFilter implements ClientRequestFilter {

    public static final String HEADER = "X-Stamp";

    @Override
    public void filter(ClientRequestContext requestContext) {
        requestContext.getHeaders().putSingle(HEADER, "native");
    }
}

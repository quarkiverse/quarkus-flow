package io.quarkiverse.flow.deployment.test.http.spi;

import jakarta.ws.rs.client.ClientRequestContext;

import io.quarkiverse.flow.internal.FlowHttpClientRequestFilter;
import io.vertx.core.http.HttpClientRequest;

/**
 * Tags each request with the identity of the client that sent it, and marks the Vert.x requests it customizes.
 */
public class RecordingRequestFilter implements FlowHttpClientRequestFilter {

    static final String HEADER = "X-Flow-Test-Filter";
    static final String CUSTOMIZED_HEADER = "X-Flow-Test-Customized";

    @Override
    public void filter(ClientRequestContext request) {
        request.getHeaders().putSingle(HEADER, Integer.toString(System.identityHashCode(request.getClient())));
    }

    @Override
    public void customizeRequest(HttpClientRequest request) {
        request.putHeader(CUSTOMIZED_HEADER, "true");
    }
}

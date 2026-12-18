package io.quarkiverse.flow.deployment.test.http.providers;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;
import jakarta.ws.rs.client.ClientRequestFilter;

/**
 * Produces a filter through a producer method: producer beans are not accepted as Flow HTTP providers.
 */
@Singleton
public class FilterProducer {

    @Produces
    @Singleton
    ClientRequestFilter producedFilter() {
        return requestContext -> requestContext.getHeaders().putSingle("X-Produced", "never");
    }
}

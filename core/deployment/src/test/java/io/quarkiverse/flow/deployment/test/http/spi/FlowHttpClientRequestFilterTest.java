package io.quarkiverse.flow.deployment.test.http.spi;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URL;
import java.util.Map;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import io.quarkiverse.flow.internal.FlowHttpClientRequestFilter;
import io.quarkus.arc.Arc;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.smallrye.common.annotation.Identifier;

/**
 * Filters contributed through {@link FlowHttpClientRequestFilter} are registered on the default client and on named
 * clients.
 */
class FlowHttpClientRequestFilterTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(FilteredHttpFlows.class, FilteredHttpFlows.DefaultClientFlow.class,
                            FilteredHttpFlows.NamedClientFlow.class, HeaderEchoResource.class,
                            RecordingRequestFilter.class)
                    .addAsServiceProvider(FlowHttpClientRequestFilter.class, RecordingRequestFilter.class))
            .overrideConfigKey("quarkus.http.test-port", "0")
            .overrideConfigKey("quarkus.flow.http.client.workflow.spiNamed.name", "spiClient")
            .overrideConfigKey("quarkus.flow.http.client.named.spiClient.connect-timeout", "3000");

    @TestHTTPResource
    URL baseUrl;

    @Test
    @DisplayName("test_spi_filters_are_registered_on_default_and_named_clients")
    void test_spi_filters_are_registered_on_default_and_named_clients() {
        Map<String, Object> defaultClient = echo(FilteredHttpFlows.DefaultClientFlow.class);
        Map<String, Object> namedClient = echo(FilteredHttpFlows.NamedClientFlow.class);

        assertThat((String) defaultClient.get("filteredBy")).as("default client is filtered").isNotBlank();
        assertThat((String) namedClient.get("filteredBy")).as("named client is filtered").isNotBlank();
        assertThat(namedClient.get("filteredBy")).as("the routed workflow uses a different client")
                .isNotEqualTo(defaultClient.get("filteredBy"));
    }

    @Test
    @DisplayName("test_spi_filters_customize_the_vertx_requests_of_default_and_named_clients")
    void test_spi_filters_customize_the_vertx_requests_of_default_and_named_clients() {
        assertThat(echo(FilteredHttpFlows.DefaultClientFlow.class)).as("default client")
                .containsEntry("customized", "true");
        assertThat(echo(FilteredHttpFlows.NamedClientFlow.class)).as("named client")
                .containsEntry("customized", "true");
    }

    private Map<String, Object> echo(Class<?> flow) {
        WorkflowDefinition definition = Arc.container()
                .instance(WorkflowDefinition.class, Identifier.Literal.of(flow.getName()))
                .get();
        return definition
                .instance(Map.of("baseUrl", baseUrl.toString().replaceAll("/$", "")))
                .start()
                .join()
                .asMap()
                .orElseThrow();
    }
}

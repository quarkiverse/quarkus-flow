package io.quarkiverse.flow.deployment.test.http.providers;

import static io.quarkiverse.flow.deployment.test.http.providers.ProvidersTestSupport.baseUrl;
import static io.quarkiverse.flow.deployment.test.http.providers.ProvidersTestSupport.lastRequest;
import static io.quarkiverse.flow.deployment.test.http.providers.ProvidersTestSupport.run;
import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class NamedClientWithRuntimeConfigProvidersTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(SignedFlow.class, EchoFlow.class, HeaderStampFilter.class, ProvidersTestSupport.class))
            .overrideConfigKey("org.acme.base", baseUrl())
            .overrideConfigKey("quarkus.flow.http.client.named.tuned.read-timeout", "10000")
            .overrideConfigKey("quarkus.flow.http.client.named.tuned.providers", HeaderStampFilter.class.getName())
            .overrideConfigKey("quarkus.flow.http.client.workflow.signed.name", "tuned");

    @BeforeEach
    void resetWireMock() {
        ProvidersTestSupport.resetRequests();
    }

    @Test
    @DisplayName("A named client with runtime properties also registers its build-time providers")
    void named_client_with_runtime_config_registers_providers() {
        run(SignedFlow.class);
        run(EchoFlow.class);

        assertThat(lastRequest("/signed").getHeader(HeaderStampFilter.HEADER)).isEqualTo("plain");
        assertThat(lastRequest("/echo").containsHeader(HeaderStampFilter.HEADER)).isFalse();
    }
}

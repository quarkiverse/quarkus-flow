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

public class DefaultClientProvidersTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(SignedFlow.class, EchoFlow.class, HeaderStampFilter.class, ProvidersTestSupport.class))
            .overrideConfigKey("org.acme.base", baseUrl())
            .overrideConfigKey("quarkus.flow.http.client.providers", HeaderStampFilter.class.getName())
            .overrideConfigKey("quarkus.flow.http.client.named.other.read-timeout", "10000")
            .overrideConfigKey("quarkus.flow.http.client.workflow.signed.name", "other");

    @BeforeEach
    void resetWireMock() {
        ProvidersTestSupport.resetRequests();
    }

    @Test
    @DisplayName("Providers of the default client apply to workflows using the default client")
    void default_client_providers_apply_to_default_client() {
        run(EchoFlow.class);

        assertThat(lastRequest("/echo").getHeader(HeaderStampFilter.HEADER)).isEqualTo("plain");
    }

    @Test
    @DisplayName("Named clients do not inherit the providers of the default client")
    void named_client_does_not_inherit_default_providers() {
        run(SignedFlow.class);

        assertThat(lastRequest("/signed").containsHeader(HeaderStampFilter.HEADER)).isFalse();
    }
}

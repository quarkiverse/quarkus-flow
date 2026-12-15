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

import io.quarkus.arc.Arc;
import io.quarkus.test.QuarkusExtensionTest;

public class NamedClientProvidersTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addClasses(SignedFlow.class, EchoFlow.class, HeaderStampFilter.class, InjectedStampFilter.class,
                            ApplicationScopedStampFilter.class,
                            UnrelatedFilter.class,
                            ProvidersTestSupport.class))
            .overrideConfigKey("org.acme.base", baseUrl())
            .overrideConfigKey("test.stamp", "from-cdi")
            .overrideConfigKey("quarkus.flow.http.client.named.signer.providers",
                    HeaderStampFilter.class.getName() + "," + InjectedStampFilter.class.getName() + ","
                            + ApplicationScopedStampFilter.class.getName())
            .overrideConfigKey("quarkus.flow.http.client.workflow.signed.name", "signer");

    @BeforeEach
    void resetWireMock() {
        ProvidersTestSupport.resetRequests();
    }

    @Test
    @DisplayName("Providers of a named client apply only to the workflows routed to it")
    void named_client_providers_apply_only_to_routed_workflow() {
        run(SignedFlow.class);
        run(EchoFlow.class);

        assertThat(lastRequest("/signed").getHeader(HeaderStampFilter.HEADER)).isEqualTo("plain");
        assertThat(lastRequest("/echo").containsHeader(HeaderStampFilter.HEADER)).isFalse();
    }

    @Test
    @DisplayName("A provider that is a CDI bean is resolved from the container and receives injection")
    void cdi_bean_provider_receives_injection() {
        run(SignedFlow.class);

        assertThat(lastRequest("/signed").getHeader(InjectedStampFilter.HEADER)).isEqualTo("from-cdi");
    }

    @Test
    @DisplayName("A normal-scoped filter bean is registered through its client proxy")
    void application_scoped_provider_is_applied() {
        run(SignedFlow.class);

        assertThat(lastRequest("/signed").getHeader(ApplicationScopedStampFilter.HEADER)).isEqualTo("proxy");
    }

    @Test
    @DisplayName("Only filter beans listed in providers are kept: unrelated unused filter beans are still removed")
    void unrelated_filter_bean_is_removed() {
        assertThat(Arc.container().instance(UnrelatedFilter.class).isAvailable()).isFalse();
        assertThat(Arc.container().instance(HeaderStampFilter.class).isAvailable()).isTrue();
    }
}

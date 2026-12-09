package io.quarkiverse.flow.oidc.deployment.test.metrics;

import static org.awaitility.Awaitility.await;

import java.time.Duration;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * Flow metrics are on when Micrometer is present and {@code quarkus.flow.metrics.enabled} isn't set.
 */
public class FlowOidcMetricsEnabledTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class))
            .overrideConfigKey("quarkus.flow.oidc.token-cache.monitor-interval", "100ms")
            .overrideConfigKey("quarkus.keycloak.devservices.enabled", "false");

    @Inject
    MeterRegistry registry;

    @Test
    @DisplayName("flow_metrics_on_by_default_publish_the_oidc_cache_size")
    void flow_metrics_on_by_default_publish_the_oidc_cache_size() {
        await().atMost(Duration.ofSeconds(5))
                .until(() -> registry.find("quarkus.flow.oidc.token.cache.size").gauge() != null);
    }
}

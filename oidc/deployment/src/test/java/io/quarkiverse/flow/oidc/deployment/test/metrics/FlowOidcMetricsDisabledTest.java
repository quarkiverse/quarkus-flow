package io.quarkiverse.flow.oidc.deployment.test.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.inject.Inject;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.test.QuarkusExtensionTest;

/**
 * The token cache monitor reports its evictions every 100ms, which would register the OIDC metrics.
 */
public class FlowOidcMetricsDisabledTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class))
            .overrideConfigKey("quarkus.flow.metrics.enabled", "false")
            .overrideConfigKey("quarkus.flow.oidc.token-cache.monitor-interval", "100ms")
            .overrideConfigKey("quarkus.keycloak.devservices.enabled", "false");

    @Inject
    MeterRegistry registry;

    @Test
    @DisplayName("disabled_flow_metrics_publish_no_oidc_metric")
    void disabled_flow_metrics_publish_no_oidc_metric() throws InterruptedException {
        // Several monitor runs; a negative check can't wait for an event
        Thread.sleep(1_000);

        assertThat(registry.getMeters()).noneMatch(meter -> meter.getId().getName().contains(".oidc."));
    }
}

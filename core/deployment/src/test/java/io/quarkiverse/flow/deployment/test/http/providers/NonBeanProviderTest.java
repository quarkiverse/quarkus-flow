package io.quarkiverse.flow.deployment.test.http.providers;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class NonBeanProviderTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addClass(PlainFilter.class))
            .overrideConfigKey("quarkus.flow.http.client.named.plain.providers", PlainFilter.class.getName())
            .assertException(t -> assertThat(t)
                    .hasStackTraceContaining(PlainFilter.class.getName())
                    .hasStackTraceContaining("'plain'")
                    .hasStackTraceContaining("@Singleton"));

    @Test
    @DisplayName("A filter class that is not a CDI bean fails the application startup")
    void non_bean_provider_fails_startup() {
        // assertion performed by assertException
    }
}

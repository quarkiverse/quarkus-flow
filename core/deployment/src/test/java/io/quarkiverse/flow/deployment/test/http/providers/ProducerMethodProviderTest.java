package io.quarkiverse.flow.deployment.test.http.providers;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class ProducerMethodProviderTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class).addClass(FilterProducer.class))
            .overrideConfigKey("quarkus.flow.http.client.providers", FilterProducer.class.getName())
            .assertException(t -> assertThat(t)
                    .hasStackTraceContaining(FilterProducer.class.getName())
                    .hasStackTraceContaining("'default'")
                    .hasStackTraceContaining("@Singleton"));

    @Test
    @DisplayName("A filter produced by a producer method is rejected: providers must be class beans")
    void producer_method_provider_fails_build() {
        // assertion performed by assertException
    }
}

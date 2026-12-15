package io.quarkiverse.flow.deployment.test.http.providers;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.test.QuarkusExtensionTest;

public class UnknownProviderClassTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class))
            .overrideConfigKey("quarkus.flow.http.client.providers", "org.acme.DoesNotExist")
            .assertException(t -> assertThat(t)
                    .hasStackTraceContaining("org.acme.DoesNotExist")
                    .hasStackTraceContaining("'default'")
                    .hasStackTraceContaining("@Singleton"));

    @Test
    @DisplayName("An unknown provider class fails the application startup")
    void unknown_provider_class_fails_startup() {
        // assertion performed by assertException
    }
}

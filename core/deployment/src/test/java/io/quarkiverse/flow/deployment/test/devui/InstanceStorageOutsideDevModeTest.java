package io.quarkiverse.flow.deployment.test.devui;

import static org.assertj.core.api.Assertions.assertThat;

import org.jboss.shrinkwrap.api.ShrinkWrap;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.jboss.shrinkwrap.api.spec.JavaArchive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkus.arc.impl.ArcContainerImpl;
import io.quarkus.test.QuarkusExtensionTest;

public class InstanceStorageOutsideDevModeTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .setArchiveProducer(() -> ShrinkWrap.create(JavaArchive.class)
                    .addAsResource(new StringAsset("""
                            quarkus.flow.devui.backend.storage.enabled=true
                            quarkus.http.port=0
                            quarkus.http.test-port=0
                            """),
                            "application.properties")
                    .addClasses(DevUIWorkflow.class));

    @Test
    @DisplayName("Enabling the instance storage registers nothing outside dev mode")
    void nothing_is_registered_outside_dev_mode() {
        assertThat(ArcContainerImpl.instance().getBeans())
                .extracting(bean -> bean.getBeanClass().getName())
                .contains(DevUIWorkflow.class.getName())
                .noneMatch(beanClass -> beanClass.startsWith("io.quarkiverse.flow.devui."));
    }
}

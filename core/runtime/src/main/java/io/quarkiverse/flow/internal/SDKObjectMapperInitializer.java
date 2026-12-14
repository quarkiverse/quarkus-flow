package io.quarkiverse.flow.internal;

import cloud.openworkflow.sdk.impl.jackson.ObjectMapperFactoryProvider;
import io.quarkus.arc.runtime.BeanContainer;
import tools.jackson.databind.ObjectMapper;

/**
 * Startup action of the {@code io.quarkiverse.flow.object-mapper} service.
 */
public final class SDKObjectMapperInitializer {

    private SDKObjectMapperInitializer() {
    }

    /**
     * Replace the static ObjectMapper from the SDK with Quarkus' bean if presented on classpath
     */
    public static void injectQuarkusObjectMapper(BeanContainer beanContainer) {
        ObjectMapper mapper = beanContainer.beanInstance(ObjectMapper.class);
        if (mapper != null) {
            ObjectMapperFactoryProvider.instance().setFactory(() -> mapper);
        }
    }
}

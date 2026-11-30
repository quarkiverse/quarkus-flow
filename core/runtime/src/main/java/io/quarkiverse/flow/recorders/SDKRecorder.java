package io.quarkiverse.flow.recorders;

import cloud.openworkflow.sdk.impl.jackson.ObjectMapperFactoryProvider;
import io.quarkus.arc.runtime.BeanContainer;
import io.quarkus.runtime.annotations.Recorder;
import tools.jackson.databind.ObjectMapper;

@Recorder
public class SDKRecorder {
    /**
     * Replace the static ObjectMapper from the SDK with Quarkus' bean if presented on classpath
     */
    public void injectQuarkusObjectMapper(BeanContainer beanContainer) {
        ObjectMapper mapper = beanContainer.beanInstance(ObjectMapper.class);
        if (mapper != null) {
            ObjectMapperFactoryProvider.instance().setFactory(() -> mapper);
        }
    }
}

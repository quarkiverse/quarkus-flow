package io.quarkiverse.flow.devui;

import jakarta.inject.Singleton;

import io.quarkus.jackson.JsonMapperBuilderCustomizer;
import tools.jackson.databind.json.JsonMapper.Builder;
import tools.jackson.databind.module.SimpleModule;

@Singleton
public class LifecycleManagementBackendObjectMapperCustomizer implements JsonMapperBuilderCustomizer {

    @Override
    public void customize(Builder builder) {
        SimpleModule simpleModule = new SimpleModule();
        simpleModule.addSerializer(FlowInstance.class, new FlowInstanceSerializer());
        simpleModule.addDeserializer(FlowInstance.class, new FlowInstanceDeserializer());
        builder.addModule(simpleModule);
    }
}

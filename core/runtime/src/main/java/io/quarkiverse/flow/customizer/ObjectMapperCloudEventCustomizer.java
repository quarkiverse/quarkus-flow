package io.quarkiverse.flow.customizer;

import jakarta.enterprise.context.ApplicationScoped;

import io.cloudevents.jackson3.JsonFormat;
import io.quarkus.arc.Unremovable;
import io.quarkus.jackson.JsonMapperBuilderCustomizer;
import tools.jackson.databind.json.JsonMapper.Builder;

@ApplicationScoped
@Unremovable
public class ObjectMapperCloudEventCustomizer implements JsonMapperBuilderCustomizer {

    @Override
    public void customize(Builder builder) {
        builder.addModule(JsonFormat.getCloudEventJacksonModule());
    }
}

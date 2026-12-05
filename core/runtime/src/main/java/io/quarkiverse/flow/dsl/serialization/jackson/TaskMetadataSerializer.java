package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.TaskMetadata;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

public class TaskMetadataSerializer extends ValueSerializer<TaskMetadata> {
    @Override
    public void serialize(TaskMetadata value, JsonGenerator gen, SerializationContext ctxt) {
        SerializationUtils.serializeMap(gen, value.getAdditionalProperties());
    }
}

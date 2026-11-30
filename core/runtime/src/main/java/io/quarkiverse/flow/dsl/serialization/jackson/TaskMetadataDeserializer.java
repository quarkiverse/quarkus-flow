package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.TaskMetadata;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public class TaskMetadataDeserializer extends ValueDeserializer<TaskMetadata> {

    @Override
    public TaskMetadata deserialize(JsonParser p, DeserializationContext ctxt) {
        TaskMetadata result = new TaskMetadata();
        SerializationUtils.deserializeMap(p, ctxt, result.getAdditionalProperties());
        return result;
    }

    @Override
    public Class<?> handledType() {
        return TaskMetadata.class;
    }

}

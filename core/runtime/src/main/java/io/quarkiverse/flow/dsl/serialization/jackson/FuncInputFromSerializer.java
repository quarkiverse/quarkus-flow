package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.InputFrom;
import cloud.openworkflow.sdk.api.types.jackson.InputFromSerializer;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;

public class FuncInputFromSerializer extends InputFromSerializer {

    public void serialize(InputFrom value, JsonGenerator gen, SerializationContext serializers) {
        if (SerializationUtils.isFilterSerializable(value.getObject())) {
            SerializationUtils.serializeObjectWithType(gen, value.getObject());
        } else {
            super.serialize(value, gen, serializers);
        }
    }
}

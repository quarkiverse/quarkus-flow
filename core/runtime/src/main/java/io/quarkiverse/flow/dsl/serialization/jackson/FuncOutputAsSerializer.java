package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.OutputAs;
import cloud.openworkflow.sdk.api.types.jackson.OutputAsSerializer;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;

public class FuncOutputAsSerializer extends OutputAsSerializer {

    public void serialize(OutputAs value, JsonGenerator gen, SerializationContext serializers) {
        if (SerializationUtils.isFilterSerializable(value.getObject())) {
            SerializationUtils.serializeObjectWithType(gen, value.getObject());
        } else {
            super.serialize(value, gen, serializers);
        }
    }
}

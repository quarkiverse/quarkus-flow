package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.FunctionArguments;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

public class FunctionArgumentsSerializer extends ValueSerializer<FunctionArguments> {

    @Override
    public void serialize(FunctionArguments value, JsonGenerator gen, SerializationContext serializers) {
        SerializationUtils.serializeMap(gen, value.getAdditionalProperties());
    }
}

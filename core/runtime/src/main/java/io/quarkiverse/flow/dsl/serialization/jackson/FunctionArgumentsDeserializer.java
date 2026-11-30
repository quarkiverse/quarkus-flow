package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.FunctionArguments;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public class FunctionArgumentsDeserializer extends ValueDeserializer<FunctionArguments> {

    @Override
    public FunctionArguments deserialize(JsonParser p, DeserializationContext ctxt) {
        FunctionArguments result = new FunctionArguments();
        SerializationUtils.deserializeMap(p, ctxt, result.getAdditionalProperties());
        return result;

    }

    @Override
    public Class<?> handledType() {
        return FunctionArguments.class;
    }

}

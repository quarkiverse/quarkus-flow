package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.OutputAs;
import cloud.openworkflow.sdk.api.types.jackson.OutputAsDeserializer;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;

public class FuncOutputAsDeserializer extends OutputAsDeserializer {

    @Override
    public OutputAs deserialize(JsonParser p, DeserializationContext ctxt) {
        return SerializationUtils.deserializeFilterClass(
                p, ctxt, f -> new OutputAs().withObject(f), OutputAs.class);
    }
}

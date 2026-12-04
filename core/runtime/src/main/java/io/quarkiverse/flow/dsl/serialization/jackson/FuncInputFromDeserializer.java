package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.InputFrom;
import cloud.openworkflow.sdk.api.types.jackson.InputFromDeserializer;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;

public class FuncInputFromDeserializer extends InputFromDeserializer {

    @Override
    public InputFrom deserialize(JsonParser parser, DeserializationContext dctx) {
        return SerializationUtils.deserializeFilterClass(
                parser, dctx, f -> new InputFrom().withObject(f), InputFrom.class);
    }
}

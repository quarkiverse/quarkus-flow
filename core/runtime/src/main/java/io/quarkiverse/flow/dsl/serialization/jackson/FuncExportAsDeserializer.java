package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.ExportAs;
import cloud.openworkflow.sdk.api.types.jackson.ExportAsDeserializer;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;

public class FuncExportAsDeserializer extends ExportAsDeserializer {

    @Override
    public ExportAs deserialize(JsonParser p, DeserializationContext ctxt) {
        return SerializationUtils.deserializeFilterClass(
                p, ctxt, f -> new ExportAs().withObject(f), ExportAs.class);
    }
}

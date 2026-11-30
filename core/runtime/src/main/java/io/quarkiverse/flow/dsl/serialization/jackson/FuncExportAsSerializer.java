package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.ExportAs;
import cloud.openworkflow.sdk.api.types.jackson.ExportAsSerializer;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;

public class FuncExportAsSerializer extends ExportAsSerializer {
    @Override
    public void serialize(ExportAs value, JsonGenerator gen, SerializationContext serializers) {
        if (SerializationUtils.isFilterSerializable(value.getObject())) {
            SerializationUtils.serializeObjectWithType(gen, value.getObject());
        } else {
            super.serialize(value, gen, serializers);
        }
    }
}

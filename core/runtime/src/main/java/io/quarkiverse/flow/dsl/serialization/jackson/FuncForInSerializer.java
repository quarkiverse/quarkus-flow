package io.quarkiverse.flow.dsl.serialization.jackson;

import cloud.openworkflow.sdk.api.types.ForIn;
import cloud.openworkflow.sdk.api.types.jackson.ForInSerializer;
import io.quarkiverse.flow.dsl.types.utils.ForTaskFunction;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;

public class FuncForInSerializer extends ForInSerializer {

    @Override
    public void serialize(ForIn value, JsonGenerator gen, SerializationContext serializers) {
        boolean collectionFunction = ForTaskFunction.hasCollectionFunction(value);
        if (collectionFunction) {
            SerializationUtils.serializeCollection(gen, value.getForInInlineArray());
        } else {
            super.serialize(value, gen, serializers);
        }
    }
}

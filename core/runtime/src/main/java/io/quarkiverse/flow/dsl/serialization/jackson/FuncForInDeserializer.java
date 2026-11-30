package io.quarkiverse.flow.dsl.serialization.jackson;

import java.util.ArrayList;

import cloud.openworkflow.sdk.api.types.ForIn;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ValueDeserializer;

public class FuncForInDeserializer extends ValueDeserializer<ForIn> {

    @Override
    public ForIn deserialize(JsonParser p, DeserializationContext ctxt) {
        JsonNode node = ctxt.readTree(p);
        if (node.isString()) {
            return new ForIn().withForInExpression(node.stringValue());
        } else if (node.isArray()) {
            return new ForIn()
                    .withForInInlineArray(SerializationUtils.deserializeCollection(node, ctxt, new ArrayList<>()));
        } else {
            throw DatabindException.from(ctxt, "Unable to deserialize ForIn structure from json " + node);
        }
    }

    @Override
    public Class<?> handledType() {
        return ForIn.class;
    }

}

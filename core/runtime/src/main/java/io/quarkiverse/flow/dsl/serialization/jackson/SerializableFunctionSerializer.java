package io.quarkiverse.flow.dsl.serialization.jackson;

import java.lang.invoke.SerializedLambda;
import java.util.Optional;

import io.quarkiverse.flow.dsl.types.utils.ReflectionUtils;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

public class SerializableFunctionSerializer extends ValueSerializer<Object> {

    @Override
    public void serialize(Object value, JsonGenerator gen, SerializationContext serializers) {
        Optional<SerializedLambda> serializedLambda = ReflectionUtils.serializedFromFunction(value);
        if (serializedLambda.isPresent()) {
            gen.writePOJO(serializedLambda.orElseThrow());
        } else {
            gen.writeString(value.toString());
        }
    }

    @Override
    public Class<?> handledType() {
        return Object.class;
    }

}

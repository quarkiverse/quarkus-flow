package io.quarkiverse.flow.dsl.serialization.jackson;

import java.lang.invoke.SerializedLambda;

import io.quarkiverse.flow.dsl.types.utils.ReflectionUtils;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

public class FunctionDeserializer<T> extends ValueDeserializer<T> {

    private final Class<T> objectClass;

    public FunctionDeserializer(Class<T> objectClass) {
        this.objectClass = objectClass;
    }

    @Override
    public T deserialize(JsonParser p, DeserializationContext ctxt) {
        try {
            return objectClass.cast(
                    ReflectionUtils.functionFromSerialized(p.readValueAs(SerializedLambda.class)));
        } catch (ReflectiveOperationException e) {
            throw SerializationUtils.fromReflective(ctxt, e);
        }

    }
}

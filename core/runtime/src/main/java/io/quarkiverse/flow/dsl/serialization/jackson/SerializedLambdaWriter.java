package io.quarkiverse.flow.dsl.serialization.jackson;

import java.lang.invoke.SerializedLambda;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ser.BeanPropertyWriter;

public class SerializedLambdaWriter extends BeanPropertyWriter {

    private static final long serialVersionUID = 1L;

    public SerializedLambdaWriter(BeanPropertyWriter base) {
        super(base);
    }

    @Override
    public void serializeAsProperty(Object bean, JsonGenerator g, SerializationContext ctxt) {
        SerializedLambda sl = (SerializedLambda) bean;
        int size = sl.getCapturedArgCount();
        if (size > 0) {
            g.writeArrayPropertyStart(SerializedLambdaDeserializer.CAPTURED_ARGS);
            for (int i = 0; i < size; i++) {
                SerializationUtils.serializeObjectWithType(g, sl.getCapturedArg(i));
            }
            g.writeEndArray();
        }
    }
}

package io.quarkiverse.flow.dsl.serialization.jackson;

import java.lang.invoke.SerializedLambda;

import io.quarkiverse.flow.dsl.types.utils.ReflectionUtils;
import tools.jackson.core.JsonParser;
import tools.jackson.core.TreeNode;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

public class SerializedLambdaDeserializer extends ValueDeserializer<SerializedLambda> {

    static final String CAPTURING_CLASS = "capturingClass";
    static final String FUNCTIONAL_CLASS = "functionalInterfaceClass";
    static final String FUNCTIONAL_METHOD_NAME = "functionalInterfaceMethodName";
    static final String FUNCTIONAL_METHOD_SIGNATURE = "functionalInterfaceMethodSignature";
    static final String METHOD_KIND = "implMethodKind";
    static final String METHOD_CLASS = "implClass";
    static final String METHOD_NAME = "implMethodName";
    static final String METHOD_SIGNATURE = "implMethodSignature";
    static final String METHOD_TYPE = "instantiatedMethodType";
    static final String CAPTURED_ARGS = "capturedArgs";

    @Override
    public SerializedLambda deserialize(JsonParser p, DeserializationContext ctxt) {
        TreeNode tree = p.readValueAsTree();

        if (tree instanceof ObjectNode node) {
            try {
                return new SerializedLambda(
                        ReflectionUtils.loadCapturingClass(node.get(CAPTURING_CLASS).asString()),
                        node.get(FUNCTIONAL_CLASS).asString(),
                        node.get(FUNCTIONAL_METHOD_NAME).asString(),
                        node.get(FUNCTIONAL_METHOD_SIGNATURE).asString(),
                        node.get(METHOD_KIND).asInt(),
                        node.get(METHOD_CLASS).asString(),
                        node.get(METHOD_NAME).asString(),
                        node.get(METHOD_SIGNATURE).asString(),
                        node.get(METHOD_TYPE).asString(),
                        fromArray(ctxt, (ArrayNode) node.get(CAPTURED_ARGS)));
            } catch (ClassNotFoundException e) {
                throw SerializationUtils.fromReflective(ctxt, e);
            }

        } else {
            throw DatabindException.from(ctxt,
                    "Node "
                            + tree
                            + " is not an object and therefore cannot be converted into SerializedLambda");
        }
    }

    private Object[] fromArray(DeserializationContext ctxt, ArrayNode node) {
        if (node == null) {
            return new Object[0];
        } else {
            Object[] result = new Object[node.size()];
            for (int i = 0; i < result.length; i++) {
                result[i] = SerializationUtils.deserializeObjectWithType(ctxt, node.get(i));
            }
            return result;
        }
    }
}

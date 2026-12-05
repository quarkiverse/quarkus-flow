package io.quarkiverse.flow.dsl.serialization.jackson;

import java.lang.invoke.SerializedLambda;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.function.Function;

import cloud.openworkflow.sdk.serialization.DeserializeHelper;
import io.quarkiverse.flow.dsl.types.FilterSerializable;
import io.quarkiverse.flow.dsl.types.FunctionObject;
import io.quarkiverse.flow.dsl.types.utils.ReflectionUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.BigIntegerNode;
import tools.jackson.databind.node.BinaryNode;
import tools.jackson.databind.node.BooleanNode;
import tools.jackson.databind.node.DecimalNode;
import tools.jackson.databind.node.DoubleNode;
import tools.jackson.databind.node.FloatNode;
import tools.jackson.databind.node.IntNode;
import tools.jackson.databind.node.LongNode;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.ShortNode;
import tools.jackson.databind.node.StringNode;

class SerializationUtils {

    private SerializationUtils() {
    }

    private static final String TYPE = "type";
    private static final String VALUE = "value";

    private static final List<String> ALLOWED_PACKAGE_PREFIXES = List.of(
            "io.quarkiverse.flow.",
            "cloud.openworkflow.sdk.",
            "io.quarkus.",
            "java.util.");

    static boolean isAllowedType(String className) {
        for (String prefix : ALLOWED_PACKAGE_PREFIXES) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public static void serializeObjectWithType(JsonGenerator gen, Object value) {
        if (value == null) {
            gen.writeNull();
        } else if (value instanceof Boolean bool) {
            gen.writeBoolean(bool);
        } else if (value instanceof String s) {
            gen.writeString(s);
        } else if (value instanceof Short num) {
            gen.writeNumber(num);
        } else if (value instanceof Integer num) {
            gen.writeNumber(num);
        } else if (value instanceof Long num) {
            gen.writeNumber(num);
        } else if (value instanceof Float num) {
            gen.writeNumber(num);
        } else if (value instanceof Double num) {
            gen.writeNumber(num);
        } else if (value instanceof BigDecimal num) {
            gen.writeNumber(num);
        } else if (value instanceof BigInteger num) {
            gen.writeNumber(num);
        } else if (value instanceof Byte num) {
            gen.writeNumber(num);
        } else if (value instanceof byte[] bytes) {
            gen.writeBinary(bytes);
        } else if (value instanceof Character c) {
            gen.writeRaw(c);
        } else {
            gen.writeStartObject();
            if (value instanceof FunctionObject) {
                gen.writeStringProperty(TYPE, SerializedLambda.class.getName());
                try {
                    gen.writePOJOProperty(VALUE, ReflectionUtils.serializedLambda(value));
                } catch (ReflectiveOperationException e) {
                    throw fromReflective(gen, e);
                }
            } else {
                gen.writeStringProperty(TYPE, value.getClass().getName());
                if (value instanceof Optional optional) {
                    writeOptionalWithType(gen, optional);
                } else if (value instanceof Map map) {
                    serializeMap(gen, map);
                } else if (value instanceof Collection col) {
                    serializeCollection(gen, col);
                } else {
                    gen.writePOJOProperty(VALUE, value);
                }
            }
            gen.writeEndObject();
        }
    }

    public static Object deserializeObjectWithType(DeserializationContext ctxt, JsonNode jsonNode) {
        if (jsonNode instanceof NullNode) {
            return null;
        } else if (jsonNode instanceof ObjectNode objectNode) {
            try {
                if (!objectNode.has(TYPE)) {
                    return ctxt.readTreeAsValue(objectNode, Object.class);
                }
                final String className = objectNode.get(TYPE).asString();
                if ("null".equals(className)) {
                    return null;
                }
                if (Optional.class.getName().equals(className)) {
                    return readOptionalWithType(ctxt, objectNode.has(VALUE) ? objectNode.get(VALUE) : null);
                }

                if (!objectNode.has(VALUE)) {
                    return ctxt.readTreeAsValue(objectNode, Object.class);
                }
                if (SerializedLambda.class.getName().equals(className)) {

                    return ReflectionUtils
                            .functionFromSerialized(ctxt.readTreeAsValue(objectNode.get(VALUE), SerializedLambda.class));

                }
                if (Class.class.getName().equals(className)) {
                    return ReflectionUtils.loadClass(objectNode.get(VALUE).asString());
                }
                if (isAllowedType(className)) {
                    Class<?> clazz = ReflectionUtils.loadClass(className);
                    if (Map.class.isAssignableFrom(clazz)) {
                        return deserializeMap(objectNode.get(VALUE), ctxt,
                                clazz.asSubclass(Map.class).getConstructor().newInstance());
                    } else if (Collection.class.isAssignableFrom(clazz)) {
                        return deserializeCollection(objectNode.get(VALUE), ctxt,
                                clazz.asSubclass(Collection.class).getConstructor().newInstance());
                    } else {
                        return ctxt.readTreeAsValue(objectNode.get(VALUE), clazz);
                    }
                }
                return ctxt.readTreeAsValue(objectNode.get(VALUE), Object.class);
            } catch (ReflectiveOperationException e) {
                throw fromReflective(ctxt, e);
            }
        } else if (jsonNode instanceof StringNode text) {
            return text.stringValue();
        } else if (jsonNode instanceof BooleanNode bool) {
            return bool.booleanValue();
        } else if (jsonNode instanceof IntNode num) {
            return num.intValue();
        } else if (jsonNode instanceof LongNode num) {
            return num.longValue();
        } else if (jsonNode instanceof ShortNode num) {
            return num.shortValue();
        } else if (jsonNode instanceof FloatNode num) {
            return num.longValue();
        } else if (jsonNode instanceof DoubleNode num) {
            return num.doubleValue();
        } else if (jsonNode instanceof BigIntegerNode num) {
            return num.bigIntegerValue();
        } else if (jsonNode instanceof DecimalNode num) {
            return num.decimalValue();
        } else if (jsonNode instanceof BinaryNode bytes) {
            return bytes.binaryValue();
        } else {
            return ctxt.readTreeAsValue(jsonNode, Object.class);
        }
    }

    public static void writeOptionalWithType(JsonGenerator gen, Optional<?> optional) {
        if (optional.isPresent()) {
            gen.writeName(VALUE);
            serializeObjectWithType(gen, optional.orElseThrow());
        }
    }

    public static Optional<?> readOptionalWithType(DeserializationContext ctxt, JsonNode objectNode) {
        return objectNode == null
                ? Optional.empty()
                : Optional.ofNullable(deserializeObjectWithType(ctxt, objectNode));
    }

    public static void serializeMap(JsonGenerator gen, Map<String, Object> map) {
        gen.writeStartObject();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            gen.writeName(entry.getKey());
            SerializationUtils.serializeObjectWithType(gen, entry.getValue());
        }
        gen.writeEndObject();
    }

    public static void deserializeMap(
            JsonParser p, DeserializationContext ctxt, Map<String, Object> map) {
        deserializeMap(ctxt.readTree(p), ctxt, map);
    }

    public static Map<String, Object> deserializeMap(
            JsonNode node, DeserializationContext ctxt, Map<String, Object> map) {
        for (Entry<String, JsonNode> item : node.properties()) {
            map.put(item.getKey(), deserializeObjectWithType(ctxt, item.getValue()));
        }
        return map;
    }

    public static void serializeCollection(JsonGenerator gen, Collection<Object> col) {
        gen.writeStartArray();
        for (Object item : col) {
            serializeObjectWithType(gen, item);
        }
        gen.writeEndArray();
    }

    public static <T extends Collection<Object>> T deserializeCollection(JsonNode jsonNode, DeserializationContext ctxt,
            T col) {
        for (JsonNode item : jsonNode) {
            col.add(deserializeObjectWithType(ctxt, item));
        }
        return col;
    }

    public static <T> T deserializeFilterClass(
            JsonParser p,
            DeserializationContext ctxt,
            Function<FilterSerializable, T> setter,
            Class<T> objectClass) {
        JsonNode treeNode = p.readValueAsTree();
        if (treeNode instanceof ObjectNode node && SerializationUtils.hasType(node)) {

            return setter.apply(
                    (FilterSerializable) SerializationUtils.deserializeObjectWithType(ctxt, node));
        } else {
            return DeserializeHelper.deserializeOneOf(
                    treeNode, ctxt, objectClass, List.of(String.class, Object.class));
        }
    }

    static JacksonException fromReflective(DeserializationContext ctxt, ReflectiveOperationException ex) {
        throw DatabindException.from(ctxt, null, ex);
    }

    static JacksonException fromReflective(JsonGenerator gen, ReflectiveOperationException e) {
        return DatabindException.from(gen, null, e);
    }

    public static boolean isFilterSerializable(Object object) {
        return object instanceof FilterSerializable;
    }

    public static boolean hasType(ObjectNode node) {
        return node.has(TYPE);
    }
}

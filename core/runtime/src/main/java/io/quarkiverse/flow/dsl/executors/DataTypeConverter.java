package io.quarkiverse.flow.dsl.executors;

import java.util.function.Function;

import cloud.openworkflow.sdk.common.ServicePriority;

public interface DataTypeConverter<T, V> extends Function<T, V>, ServicePriority<DataTypeConverter<T, V>> {
    Class<T> sourceType();

    Class<V> targetType();
}

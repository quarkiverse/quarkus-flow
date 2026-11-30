package io.quarkiverse.flow.dsl.types;

import cloud.openworkflow.sdk.impl.WorkflowContextData;

@FunctionalInterface
public interface ContextPredicate<T> extends FunctionObject {
    boolean test(T value, WorkflowContextData context);
}

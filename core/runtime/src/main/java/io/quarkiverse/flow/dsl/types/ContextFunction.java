package io.quarkiverse.flow.dsl.types;

import cloud.openworkflow.sdk.impl.WorkflowContextData;

@FunctionalInterface
public interface ContextFunction<T, R> extends FunctionObject {
    R apply(T object, WorkflowContextData workflowContext);
}

package io.quarkiverse.flow.dsl.types;

import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowContextData;

@FunctionalInterface
public interface FilterFunction<T, R> extends FunctionObject {
    R apply(T object, WorkflowContextData workflowContext, TaskContextData taskContext);
}

package io.quarkiverse.flow.dsl.types;

import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowContextData;

@FunctionalInterface
public interface FilterPredicate<T> extends FunctionObject {
    boolean test(T value, WorkflowContextData workflow, TaskContextData task);
}

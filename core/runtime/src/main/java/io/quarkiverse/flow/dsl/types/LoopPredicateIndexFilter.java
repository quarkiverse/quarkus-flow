package io.quarkiverse.flow.dsl.types;

import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowContextData;

@FunctionalInterface
public interface LoopPredicateIndexFilter<T, V> extends FunctionObject {
    boolean test(T model, V item, Integer index, WorkflowContextData workflow, TaskContextData task);
}

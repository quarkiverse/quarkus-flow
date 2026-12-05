package io.quarkiverse.flow.dsl.executors;

import java.util.Optional;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import io.quarkiverse.flow.dsl.types.FilterFunction;

public class JavaFilterFunctionCallExecutor<T, V> extends AbstractJavaCallExecutor<T, V> {

    private final FilterFunction<T, V> function;

    public JavaFilterFunctionCallExecutor(
            Optional<Class<T>> inputClass,
            Optional<Class<V>> outputClass,
            FilterFunction<T, V> function) {
        super(inputClass, outputClass);
        this.function = function;
    }

    @Override
    protected V callJavaFunction(WorkflowContext workflowContext, TaskContext taskContext, T input) {
        return function.apply(input, workflowContext, taskContext);
    }
}

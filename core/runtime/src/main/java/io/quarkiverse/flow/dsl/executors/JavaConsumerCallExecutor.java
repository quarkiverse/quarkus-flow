package io.quarkiverse.flow.dsl.executors;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.WorkflowContext;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.executors.CallableTask;

public class JavaConsumerCallExecutor<T> implements CallableTask {

    private final Optional<Class<T>> inputClass;
    private final Consumer<T> consumer;

    public JavaConsumerCallExecutor(Optional<Class<T>> inputClass, Consumer<T> consumer) {
        this.inputClass = inputClass;
        this.consumer = consumer;
    }

    @Override
    public CompletableFuture<WorkflowModel> apply(
            WorkflowContext workflowContext, TaskContext taskContext, WorkflowModel input) {
        T typed = JavaFuncUtils.convertT(input, inputClass);
        consumer.accept(typed);
        return CompletableFuture.completedFuture(input);
    }
}

package io.quarkiverse.flow.dsl;

import java.util.function.Function;

import cloud.openworkflow.sdk.api.types.CallTask;
import cloud.openworkflow.sdk.api.types.Task;
import cloud.openworkflow.sdk.api.types.TaskItem;
import cloud.openworkflow.sdk.fluent.spec.AbstractForkTaskBuilder;
import cloud.openworkflow.sdk.fluent.spec.spi.ForkTaskFluent;
import io.quarkiverse.flow.dsl.spi.ConditionalTaskBuilder;
import io.quarkiverse.flow.dsl.spi.FuncTaskTransformations;
import io.quarkiverse.flow.dsl.types.CallJava;

public class FuncForkTaskBuilder
        extends AbstractForkTaskBuilder<FuncForkTaskBuilder, FuncTaskItemListBuilder>
        implements FuncTaskTransformations<FuncForkTaskBuilder>,
        ConditionalTaskBuilder<FuncForkTaskBuilder>,
        ForkTaskFluent<FuncForkTaskBuilder, FuncTaskItemListBuilder> {

    FuncForkTaskBuilder() {
        super();
    }

    @Override
    protected FuncForkTaskBuilder self() {
        return this;
    }

    @Override
    protected FuncTaskItemListBuilder newTaskItemListBuilder(int listOffsetSize) {
        return new FuncTaskItemListBuilder(listOffsetSize);
    }

    public <T, V> FuncForkTaskBuilder branch(String name, Function<T, V> function) {
        return branch(name, function, null);
    }

    public <T, V> FuncForkTaskBuilder branch(
            String name, Function<T, V> function, Class<T> argParam) {
        return branch(name, function, argParam, null);
    }

    public <T, V> FuncForkTaskBuilder branch(
            String name, Function<T, V> function, Class<T> argParam, Class<V> returnClass) {
        this.appendBranch(
                new TaskItem(
                        this.defaultBranchName(name, this.currentOffset()),
                        new Task()
                                .withCallTask(
                                        new CallTask()
                                                .withCallFunction(CallJava.function(function, argParam, returnClass)))));
        return this;
    }

    public <T, V> FuncForkTaskBuilder branch(Function<T, V> function) {
        return this.branch(null, function);
    }
}

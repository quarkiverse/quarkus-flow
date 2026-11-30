package io.quarkiverse.flow.dsl.executors;

import java.util.Optional;

import cloud.openworkflow.sdk.api.types.SwitchItem;
import cloud.openworkflow.sdk.api.types.SwitchTask;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowMutablePosition;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.executors.SwitchExecutor.SwitchExecutorBuilder;
import io.quarkiverse.flow.dsl.types.utils.TaskPredicate;

public class JavaSwitchExecutorBuilder extends SwitchExecutorBuilder {

    protected JavaSwitchExecutorBuilder(
            WorkflowMutablePosition position, SwitchTask task, WorkflowDefinition definition) {
        super(position, task, definition);
    }

    @Override
    protected Optional<WorkflowPredicate> buildFilter(SwitchItem item) {
        Object predicate = TaskPredicate.predicate(task, item.getName());
        return predicate != null
                ? Optional.of(JavaFuncUtils.from(application, predicate))
                : super.buildFilter(item);
    }
}

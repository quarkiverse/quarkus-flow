package io.quarkiverse.flow.dsl.executors;

import cloud.openworkflow.sdk.api.types.ListenTask;
import cloud.openworkflow.sdk.api.types.Until;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowMutablePosition;
import cloud.openworkflow.sdk.impl.WorkflowPredicate;
import cloud.openworkflow.sdk.impl.executors.ListenExecutor.ListenExecutorBuilder;
import io.quarkiverse.flow.dsl.types.utils.TaskPredicate;
import io.quarkiverse.flow.dsl.types.utils.TypesUtils;

public class JavaListenExecutorBuilder extends ListenExecutorBuilder {

    protected JavaListenExecutorBuilder(
            WorkflowMutablePosition position, ListenTask task, WorkflowDefinition definition) {
        super(position, task, definition);
    }

    @Override
    protected WorkflowPredicate buildUntilPredicate(Until until) {
        Object predicate = TaskPredicate.predicate(task, TypesUtils.UNTIL_PRED_NAME);
        return predicate != null
                ? JavaFuncUtils.from(application, predicate)
                : super.buildUntilPredicate(until);
    }
}

package io.quarkiverse.flow.dsl.executors;

import cloud.openworkflow.sdk.api.types.Task;
import cloud.openworkflow.sdk.api.types.TaskBase;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowMutablePosition;
import cloud.openworkflow.sdk.impl.executors.DefaultTaskExecutorFactory;
import cloud.openworkflow.sdk.impl.executors.TaskExecutorBuilder;

public class JavaTaskExecutorFactory extends DefaultTaskExecutorFactory {

    public TaskExecutorBuilder<? extends TaskBase> getTaskExecutor(
            WorkflowMutablePosition position, Task task, WorkflowDefinition definition) {
        if (task.getForTask() != null) {
            return new JavaForExecutorBuilder(position, task.getForTask(), definition);
        } else if (task.getSwitchTask() != null) {
            return new JavaSwitchExecutorBuilder(position, task.getSwitchTask(), definition);
        } else if (task.getListenTask() != null) {
            return new JavaListenExecutorBuilder(position, task.getListenTask(), definition);
        } else {
            return super.getTaskExecutor(position, task, definition);
        }
    }
}

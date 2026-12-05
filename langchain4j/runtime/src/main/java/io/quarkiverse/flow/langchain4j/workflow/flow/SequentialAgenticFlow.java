package io.quarkiverse.flow.langchain4j.workflow.flow;

import java.util.List;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowContextData;
import dev.langchain4j.agentic.scope.DefaultAgenticScope;
import io.quarkiverse.flow.dsl.FlowWorkflowBuilder;

public abstract class SequentialAgenticFlow extends AgenticFlow {

    @Override
    public Workflow descriptor() {
        return FlowWorkflowBuilder.workflow()
                .document(buildDocument())
                .input(inputSchema())
                .tasks(tasks -> {
                    List<String> taskNames = subAgentTaskNames();
                    for (int i = 0; i < taskNames.size(); i++) {
                        final int index = i; // capture for lambda
                        String taskName = taskNames.get(i) + "-" + i;
                        tasks.function(
                                taskName,
                                fn -> fn.function(
                                        (DefaultAgenticScope scope, WorkflowContextData ctx) -> executeAgent(
                                                ctx.instanceData().id(), scope,
                                                index),
                                        DefaultAgenticScope.class)
                                        .outputAs((out, wf, tf) -> agenticScopePassthrough(tf.rawInput())));
                    }
                })
                .build();
    }
}

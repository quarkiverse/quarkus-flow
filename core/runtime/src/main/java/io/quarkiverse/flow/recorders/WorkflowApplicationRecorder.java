package io.quarkiverse.flow.recorders;

import java.util.function.Function;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import io.quarkus.arc.SyntheticCreationalContext;
import io.quarkus.runtime.ShutdownContext;
import io.quarkus.runtime.annotations.Recorder;

@Recorder
public class WorkflowApplicationRecorder {

    public Function<SyntheticCreationalContext<WorkflowApplication>, WorkflowApplication> workflowAppCreator(
            ShutdownContext shutdownContext) {
        return context -> {
            WorkflowApplicationCreator creator = context.getInjectedReference(WorkflowApplicationCreator.class);
            WorkflowApplication app = creator.create();
            shutdownContext.addShutdownTask(app::close);
            return app;
        };
    }
}

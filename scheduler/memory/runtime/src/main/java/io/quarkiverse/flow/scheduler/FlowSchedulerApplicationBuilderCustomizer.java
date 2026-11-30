package io.quarkiverse.flow.scheduler;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import io.quarkiverse.flow.recorders.WorkflowApplicationBuilderCustomizer;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class FlowSchedulerApplicationBuilderCustomizer implements WorkflowApplicationBuilderCustomizer {

    @Inject
    Instance<FlowScheduler> scheduler;

    @Override
    public void customize(WorkflowApplication.Builder builder) {
        if (scheduler.isResolvable()) {
            builder.withScheduler(scheduler.get());
        }
    }
}

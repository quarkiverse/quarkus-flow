package io.quarkiverse.flow.quartz;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;

import cloud.openworkflow.sdk.impl.WorkflowApplication;
import io.quarkiverse.flow.recorders.WorkflowApplicationBuilderCustomizer;
import io.quarkus.arc.Unremovable;

@ApplicationScoped
@Unremovable
public class FlowQuartzApplicationBuilderCustomizer implements WorkflowApplicationBuilderCustomizer {

    @Inject
    Instance<FlowQuartz> scheduler;

    @Override
    public void customize(WorkflowApplication.Builder builder) {
        if (scheduler.isResolvable()) {
            builder.withScheduler(scheduler.get());
        }
    }
}

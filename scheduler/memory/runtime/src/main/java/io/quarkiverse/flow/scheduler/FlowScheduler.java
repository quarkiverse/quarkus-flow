package io.quarkiverse.flow.scheduler;

import java.time.Duration;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.scheduler.Cancellable;
import cloud.openworkflow.sdk.impl.scheduler.EventWorkflowScheduler;
import cloud.openworkflow.sdk.impl.scheduler.ExecutorServiceWorkflowScheduler;
import cloud.openworkflow.sdk.impl.scheduler.ScheduledInstanceRunnable;
import io.quarkus.arc.lookup.LookupUnlessProperty;
import io.quarkus.scheduler.Scheduler;
import io.quarkus.scheduler.Scheduler.JobDefinition;

@ApplicationScoped
@LookupUnlessProperty(name = "quarkus.scheduler.enabled", stringValue = "false")
public class FlowScheduler extends EventWorkflowScheduler {

    @Inject
    Scheduler scheduler;

    @Inject
    ScheduledExecutorService service;

    @Override
    public Cancellable scheduleEvery(WorkflowDefinition definition, Duration interval) {
        return scheduleJob(definition, j -> j.setInterval(interval.toString()));
    }

    @Override
    public Cancellable scheduleCron(WorkflowDefinition definition, String cron) {
        return scheduleJob(definition, j -> j.setCron(cron));
    }

    @Override
    public Cancellable scheduleAfter(WorkflowDefinition definition, Duration delay) {
        return ExecutorServiceWorkflowScheduler.scheduleAfter(service, definition, delay);
    }

    @SuppressWarnings("rawtypes")
    private Cancellable scheduleJob(WorkflowDefinition definition, Consumer<JobDefinition> setup) {
        String id = jobId(definition);
        JobDefinition job = scheduler.newJob(id).setTask(t -> ScheduledInstanceRunnable.runScheduledInstance(definition,
                definition.application().modelFactory().fromNull()));
        setup.accept(job);
        job.schedule();
        return () -> scheduler.unscheduleJob(id);
    }

    protected String jobId(WorkflowDefinition definition) {
        return definition.application().idFactory().get();
    }
}

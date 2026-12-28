package io.quarkiverse.flow.devui;

import java.time.Instant;
import java.util.Optional;
import java.util.function.Consumer;

import jakarta.enterprise.context.ApplicationScoped;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.impl.TaskContext;
import cloud.openworkflow.sdk.impl.TaskContextData;
import cloud.openworkflow.sdk.impl.WorkflowModel;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import cloud.openworkflow.sdk.impl.lifecycle.TaskCancelledEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskResumedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskRetriedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskStartedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.TaskSuspendedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCancelledEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowCompletedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowExecutionListener;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowFailedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowResumedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowStartedEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowStatusEvent;
import cloud.openworkflow.sdk.impl.lifecycle.WorkflowSuspendedEvent;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.StringNode;

@ApplicationScoped
public class ManagementLifecycleListener implements WorkflowExecutionListener {

    private static final Logger log = LoggerFactory.getLogger(ManagementLifecycleListener.class);

    private final WorkflowInstanceStore store;
    private final ObjectMapper objectMapper;

    public ManagementLifecycleListener(WorkflowInstanceStore store, ObjectMapper objectMapper) {
        this.store = store;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onWorkflowStarted(WorkflowStartedEvent ev) {
        try {
            String instanceId = ev.workflowContext().instanceData().id();
            Instant now = ev.eventDate().toInstant();

            FlowInstance flowInstance = new FlowInstance(
                    instanceId,
                    ev.workflowContext().definition().workflow().getDocument().getNamespace(),
                    ev.workflowContext().definition().workflow().getDocument().getName(),
                    ev.workflowContext().definition().workflow().getDocument().getVersion(),
                    ev.workflowContext().instanceData().status(),
                    now,
                    snapshot(ev.workflowContext().instanceData().input()));

            store.saveOrUpdate(flowInstance);
            log.debug("Workflow started: {}", instanceId);
        } catch (Exception e) {
            log.error("Error handling workflow started event", e);
        }
    }

    @Override
    public void onTaskStarted(TaskStartedEvent ev) {
        updateInstanceWithTaskEvent(ev, "task.started", existing -> existing.startTaskRun(newTaskRun(ev)));
    }

    @Override
    public void onTaskCompleted(TaskCompletedEvent ev) {
        updateInstanceWithTaskEvent(ev, "task.completed", existing -> existing.endTaskRun(taskRunId(ev.taskContext()),
                run -> run.completed(epochMillis(ev), finalInput(run, ev.taskContext()),
                        snapshot(ev.taskContext().output()))));
    }

    @Override
    public void onTaskFailed(TaskFailedEvent ev) {
        try {
            String instanceId = ev.workflowContext().instanceData().id();
            Instant now = ev.eventDate().toInstant();

            Optional.ofNullable(store.findByInstanceId(instanceId)).ifPresent(existing -> {
                existing.recordTaskFailure(ev.taskContext().taskName(), now, ev.cause());
                existing.endTaskRun(taskRunId(ev.taskContext()), run -> run.failed(epochMillis(ev),
                        finalInput(run, ev.taskContext()),
                        ev.cause() == null ? null : ev.cause().getClass().getSimpleName(),
                        ev.cause() == null ? null : FlowInstance.truncate(ev.cause().getMessage())));
                store.saveOrUpdate(existing);
            });
        } catch (Exception e) {
            log.error("Error handling task failed event", e);
        }
    }

    @Override
    public void onTaskCancelled(TaskCancelledEvent ev) {
        updateInstanceWithTaskEvent(ev, "task.cancelled",
                existing -> existing.endTaskRun(taskRunId(ev.taskContext()),
                        run -> run.cancelled(epochMillis(ev), finalInput(run, ev.taskContext()))));
    }

    @Override
    public void onTaskSuspended(TaskSuspendedEvent ev) {
        updateInstanceWithTaskEvent(ev, "task.suspended");
    }

    @Override
    public void onTaskResumed(TaskResumedEvent ev) {
        updateInstanceWithTaskEvent(ev, "task.resumed");
    }

    @Override
    public void onTaskRetried(TaskRetriedEvent ev) {
        updateInstanceWithTaskEvent(ev, "task.retried", existing -> existing.startTaskRun(newTaskRun(ev)));
    }

    @Override
    public void onWorkflowCompleted(WorkflowCompletedEvent ev) {
        try {
            String instanceId = ev.workflowContext().instanceData().id();
            Instant now = ev.eventDate().toInstant();

            Optional.ofNullable(store.findByInstanceId(instanceId)).ifPresent(existing -> {
                existing.recordCompletion(now, snapshot(ev.output()));
                store.saveOrUpdate(existing);
                log.debug("Workflow completed: {}", instanceId);
            });
        } catch (Exception e) {
            log.error("Error handling workflow completed event", e);
        }
    }

    @Override
    public void onWorkflowFailed(WorkflowFailedEvent ev) {
        try {
            String instanceId = ev.workflowContext().instanceData().id();
            Instant now = ev.eventDate().toInstant();

            Optional.ofNullable(store.findByInstanceId(instanceId)).ifPresent(existing -> {
                existing.recordFailure(now, ev.cause());
                store.saveOrUpdate(existing);
                log.debug("Workflow failed: {}", instanceId);
            });
        } catch (Exception e) {
            log.error("Error handling workflow failed event", e);
        }
    }

    @Override
    public void onWorkflowCancelled(WorkflowCancelledEvent ev) {
        try {
            String instanceId = ev.workflowContext().instanceData().id();
            Optional.ofNullable(store.findByInstanceId(instanceId)).ifPresent(existing -> {
                existing.recordCancellation(ev.eventDate().toInstant());
                store.saveOrUpdate(existing);
            });
        } catch (Exception e) {
            log.error("Error handling workflow cancelled event", e);
        }
    }

    @Override
    public void onWorkflowSuspended(WorkflowSuspendedEvent ev) {
        try {
            String instanceId = ev.workflowContext().instanceData().id();
            Optional.ofNullable(store.findByInstanceId(instanceId)).ifPresent(existing -> {
                existing.recordSuspension(ev.eventDate().toInstant());
                store.saveOrUpdate(existing);
            });
        } catch (Exception e) {
            log.error("Error handling workflow suspended event", e);
        }
    }

    @Override
    public void onWorkflowResumed(WorkflowResumedEvent ev) {
        try {
            String instanceId = ev.workflowContext().instanceData().id();
            Optional.ofNullable(store.findByInstanceId(instanceId)).ifPresent(existing -> {
                existing.recordResumption(ev.eventDate().toInstant());
                store.saveOrUpdate(existing);
            });
        } catch (Exception e) {
            log.error("Error handling workflow resumed event", e);
        }
    }

    @Override
    public void onWorkflowStatusChanged(WorkflowStatusEvent ev) {
        try {
            String instanceId = ev.workflowContext().instanceData().id();
            Optional.ofNullable(store.findByInstanceId(instanceId)).ifPresent(existing -> {
                existing.recordStatusChange(ev.workflowContext().instanceData().status().name(), ev.eventDate().toInstant());
                store.saveOrUpdate(existing);
            });
        } catch (Exception e) {
            log.error("Error handling workflow status changed event", e);
        }
    }

    @Override
    public void close() {
        // no-op
    }

    private void updateInstanceWithTaskEvent(TaskEvent ev, String eventType) {
        updateInstanceWithTaskEvent(ev, eventType, existing -> {
        });
    }

    private void updateInstanceWithTaskEvent(TaskEvent ev, String eventType, Consumer<FlowInstance> taskRunUpdate) {
        try {
            String instanceId = ev.workflowContext().instanceData().id();
            Optional.ofNullable(store.findByInstanceId(instanceId)).ifPresent(existing -> {
                existing.recordTaskEvent(eventType, ev.taskContext().taskName(), ev.eventDate().toInstant());
                taskRunUpdate.accept(existing);
                store.saveOrUpdate(existing);
            });
        } catch (Exception e) {
            log.error("Error handling {} event", eventType, e);
        }
    }

    private TaskRun newTaskRun(TaskEvent ev) {
        TaskContextData task = ev.taskContext();
        Optional<TaskContext> parent = parentOf(task);
        return new TaskRun(
                taskRunId(task),
                parent.map(ManagementLifecycleListener::taskRunId).orElse(null),
                depthOf(task),
                task.taskName(),
                task.position().jsonPointer(),
                task.iteration(),
                task.retryAttempt(),
                WorkflowStatus.RUNNING,
                epochMillis(ev),
                null,
                snapshot(task.input()),
                null,
                null,
                null);
    }

    private static String taskRunId(TaskContextData task) {
        return task.position().jsonPointer() + "#" + task.iteration();
    }

    private static Optional<TaskContext> parentOf(TaskContextData task) {
        return task instanceof TaskContext context ? context.parent() : Optional.empty();
    }

    private static int depthOf(TaskContextData task) {
        return parentOf(task).map(parent -> depthOf(parent) + 1).orElse(0);
    }

    private static long epochMillis(TaskEvent ev) {
        return ev.eventDate().toInstant().toEpochMilli();
    }

    // The start event fires before input.from is applied, so the start snapshot is stale when a filter replaced the input.
    private JsonNode finalInput(TaskRun run, TaskContextData task) {
        return task.input() == task.rawInput() ? run.input() : snapshot(task.input());
    }

    private JsonNode snapshot(WorkflowModel model) {
        if (model == null) {
            return null;
        }
        try {
            return objectMapper.readTree(objectMapper.writeValueAsBytes(model));
        } catch (Exception e) {
            log.debug("Payload can't be serialized for the Dev UI", e);
            return StringNode.valueOf("[not serializable: " + model.objectClass().getSimpleName() + "]");
        }
    }
}

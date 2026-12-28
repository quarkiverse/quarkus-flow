package io.quarkiverse.flow.devui;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.enterprise.context.ApplicationScoped;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import cloud.openworkflow.sdk.impl.WorkflowStatus;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.operators.multi.processors.BroadcastProcessor;

/**
 * In-memory implementation of WorkflowInstanceStore for dev mode.
 * Data is lost when the application restarts. Of each workflow, only the most recent instances are kept;
 * instances that have not ended are never dropped.
 */
@ApplicationScoped
public class InMemoryWorkflowInstanceStore implements WorkflowInstanceStore {

    private static final int MAX_INSTANCES_PER_WORKFLOW = 100;
    private static final Logger log = LoggerFactory.getLogger(InMemoryWorkflowInstanceStore.class);
    private final Map<String, FlowInstance> flowInstancesMap = new ConcurrentHashMap<>();
    private final BroadcastProcessor<String> changes = BroadcastProcessor.create();

    @Override
    public synchronized void saveOrUpdate(FlowInstance record) {
        if (record == null) {
            log.warn("Attempted to save null or invalid WorkflowInstance");
            return;
        }
        boolean added = flowInstancesMap.put(record.getInstanceId(), record) == null;
        if (added) {
            dropOldInstances(record.getWorkflowId());
        }
        changes.onNext(record.getInstanceId());
    }

    @Override
    public Multi<String> changes() {
        return changes.onOverflow().bufferUnconditionally();
    }

    @Override
    public synchronized FlowInstance findByInstanceId(String instanceId) {
        return flowInstancesMap.get(instanceId);
    }

    @Override
    public List<FlowInstance> findByStatus(WorkflowStatus status, int page, int size) {
        if (size <= 0 || page < 0) {
            return List.of();
        }
        return flowInstancesMap.values().stream()
                .filter(wi -> status == wi.getStatus())
                .skip((long) page * size)
                .limit(size)
                .toList();
    }

    @Override
    public List<FlowInstance> findByWorkflow(WorkflowDefinitionId workflowId) {
        return flowInstancesMap.values().stream()
                .filter(instance -> workflowId.equals(instance.getWorkflowId()))
                .sorted(FlowInstanceComparators.forSort(Sort.START_TIME_DESC))
                .toList();
    }

    private void dropOldInstances(WorkflowDefinitionId workflowId) {
        List<FlowInstance> instances = findByWorkflow(workflowId);
        int excess = instances.size() - MAX_INSTANCES_PER_WORKFLOW;
        for (int i = instances.size() - 1; i >= 0 && excess > 0; i--) {
            FlowInstance instance = instances.get(i);
            if (instance.getEndTime() != null) {
                flowInstancesMap.remove(instance.getInstanceId());
                excess--;
            }
        }
    }

    @Override
    public List<FlowInstance> listAll(int page, int size, Sort sort) {
        if (size <= 0 || page < 0) {
            return List.of();
        }
        return flowInstancesMap.values().stream()
                .sorted(FlowInstanceComparators.forSort(sort))
                .skip((long) page * size)
                .limit(size)
                .toList();
    }
}

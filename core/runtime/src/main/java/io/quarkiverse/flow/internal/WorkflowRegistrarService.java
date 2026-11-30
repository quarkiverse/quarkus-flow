package io.quarkiverse.flow.internal;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.impl.WorkflowApplication;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import cloud.openworkflow.sdk.impl.WorkflowDefinitionId;
import io.quarkus.arc.Unremovable;

/**
 * Central internal API for {@link WorkflowDefinition} logic.
 */
@ApplicationScoped
@Unremovable
public class WorkflowRegistrarService {

    private final Logger LOGGER = LoggerFactory.getLogger(WorkflowRegistrarService.class.getName());

    @Inject
    WorkflowApplication application;

    public WorkflowDefinition register(Workflow workflow) {
        LOGGER.debug("Registering workflow {}", WorkflowDefinitionId.of(workflow));
        final WorkflowDefinition definition = application.workflowDefinition(workflow);
        return definition;
    }

}

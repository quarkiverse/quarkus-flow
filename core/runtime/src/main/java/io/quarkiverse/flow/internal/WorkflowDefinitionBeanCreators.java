package io.quarkiverse.flow.internal;

import java.io.IOException;
import java.io.UncheckedIOException;

import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.CreationException;

import cloud.openworkflow.sdk.api.WorkflowReader;
import cloud.openworkflow.sdk.api.types.Workflow;
import cloud.openworkflow.sdk.api.types.WorkflowMetadata;
import cloud.openworkflow.sdk.impl.WorkflowDefinition;
import io.quarkiverse.flow.FlowMetadata;
import io.quarkiverse.flow.Flowable;
import io.quarkus.arc.BeanCreator;
import io.quarkus.arc.SyntheticCreationalContext;
import io.smallrye.common.annotation.Identifier;

public final class WorkflowDefinitionBeanCreators {

    /**
     * Registers a workflow built via the Java DSL by a {@link Flowable} bean.
     */
    public static class FromFlow implements BeanCreator<WorkflowDefinition> {

        public static final String FLOW_CLASS_NAME = "flowClassName";

        @Override
        public WorkflowDefinition create(SyntheticCreationalContext<WorkflowDefinition> context) {
            final String flowDescriptorClassName = (String) context.getParams().get(FLOW_CLASS_NAME);
            try {
                final Class<?> flowClass = Class.forName(flowDescriptorClassName, true,
                        Thread.currentThread().getContextClassLoader());
                return context.getInjectedReference(WorkflowRegistrarService.class).register(
                        addFlowableMetadata((Flowable) context.getInjectedReference(flowClass, Any.Literal.INSTANCE)));
            } catch (ClassNotFoundException e) {
                throw new CreationException("Failed to create WorkflowDefinition for " + flowDescriptorClassName, e);
            }
        }
    }

    /**
     * Registers a workflow loaded from a classpath resource at runtime.
     * <p>
     * Only the resource path (not the full content) is kept in bytecode, significantly reducing the bytecode size
     * and avoiding MethodTooLargeException when registering many workflows.
     */
    public static class FromResource implements BeanCreator<WorkflowDefinition> {

        public static final String RESOURCE_PATH = "resourcePath";

        @Override
        public WorkflowDefinition create(SyntheticCreationalContext<WorkflowDefinition> context) {
            final String resourcePath = (String) context.getParams().get(RESOURCE_PATH);
            try {
                return context.getInjectedReference(WorkflowRegistrarService.class)
                        .register(WorkflowReader.readWorkflowFromClasspath(resourcePath));
            } catch (IOException e) {
                throw new UncheckedIOException("Failed to load workflow from resource: " + resourcePath, e);
            }
        }
    }

    /**
     * Delegates a versionless identifier to the versioned {@link WorkflowDefinition} bean it points to.
     */
    public static class VersionlessDelegate implements BeanCreator<WorkflowDefinition> {

        public static final String VERSIONED_IDENTIFIER = "versionedIdentifier";

        @Override
        public WorkflowDefinition create(SyntheticCreationalContext<WorkflowDefinition> context) {
            final String versionedIdentifier = (String) context.getParams().get(VERSIONED_IDENTIFIER);
            return context.getInjectedReference(WorkflowDefinition.class, Identifier.Literal.of(versionedIdentifier));
        }
    }

    private WorkflowDefinitionBeanCreators() {
    }

    private static Workflow addFlowableMetadata(Flowable flowable) {
        final Workflow workflow = flowable.descriptor();
        if (workflow.getDocument().getMetadata() == null) {
            workflow.getDocument().setMetadata(new WorkflowMetadata());
        }
        workflow.getDocument().getMetadata().setAdditionalProperty(FlowMetadata.FLOW_IDENTIFIER_CLASS,
                flowable.identifier());
        return workflow;
    }
}
